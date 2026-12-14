import { executeUpstreamJsonRequest, UpstreamHttpError } from "./httpClient.js";
import {
  normalizePixabayResponse,
  normalizeUnsplashResponse,
} from "./normalizers.js";
import { deriveRateLimitKey, InMemoryRateLimiter } from "./rateLimiter.js";
import {
  ValidationError,
  redactSensitiveText,
  validateProviderParam,
  validateSearchParams,
  validateUnsplashDownloadLocation,
} from "./validation.js";

export const PIXABAY_API_URL = "https://pixabay.com/api/";
export const UNSPLASH_SEARCH_API_URL = "https://api.unsplash.com/search/photos";

function securityHeaders(extraHeaders = {}) {
  return {
    "Content-Type": "application/json; charset=utf-8",
    "Cache-Control": "no-store",
    "X-Content-Type-Options": "nosniff",
    "Referrer-Policy": "no-referrer",
    ...extraHeaders,
  };
}

function jsonResponse(statusCode, payload, extraHeaders = {}) {
  return new Response(JSON.stringify(payload), {
    status: statusCode,
    headers: securityHeaders(extraHeaders),
  });
}

function jsonError(statusCode, code, message, extraHeaders = {}) {
  return jsonResponse(
    statusCode,
    {
      error: {
        code,
        message: redactSensitiveText(message),
      },
    },
    extraHeaders
  );
}

function buildRateHeaders(rateState) {
  const headers = {
    "X-RateLimit-Limit": String(rateState.limit),
    "X-RateLimit-Remaining": String(rateState.remaining),
    "X-RateLimit-Reset": String(rateState.resetEpochSeconds),
  };
  if (!rateState.allowed && rateState.retryAfterSeconds > 0) {
    headers["Retry-After"] = String(rateState.retryAfterSeconds);
  }
  return headers;
}

function queryParamsToObject(searchParams) {
  const obj = {};
  for (const [k, v] of searchParams.entries()) {
    obj[k] = v;
  }
  return obj;
}

function checkRateLimit({ provider, request, rateLimiter }) {
  const rateKey = deriveRateLimitKey({ provider, request });
  const state = rateLimiter.consume(rateKey);
  const headers = buildRateHeaders(state);
  if (!state.allowed) {
    return {
      allowed: false,
      response: jsonError(
        429,
        "PROXY_RATE_LIMITED",
        `Too many ${provider} stock requests. Please wait before retrying.`,
        headers
      ),
    };
  }
  return { allowed: true, headers };
}

function handleCaughtError(err, rateHeaders = {}) {
  if (err instanceof ValidationError) {
    return jsonError(err.statusCode, err.code, err.message, rateHeaders);
  }
  if (err instanceof UpstreamHttpError) {
    return jsonError(err.statusCode, err.code, err.message, {
      ...rateHeaders,
      ...err.headers,
    });
  }
  return jsonError(
    500,
    "INTERNAL_PROXY_ERROR",
    "Unexpected error while processing stock image request.",
    rateHeaders
  );
}

export function createWorkerHandler({
  searchRateLimiter = new InMemoryRateLimiter({ windowMs: 60_000, maxRequests: 30 }),
  trackingRateLimiter = new InMemoryRateLimiter({ windowMs: 60_000, maxRequests: 30 }),
  fetchImpl = globalThis.fetch,
} = {}) {
  return async function handleRequest(request, env = {}) {
    const url = new URL(request.url);
    const pathname = url.pathname.replace(/\/+$/, "") || "/";
    const method = (request.method || "GET").toUpperCase();

    if (pathname === "/health") {
      if (method !== "GET") {
        return jsonError(
          405,
          "METHOD_NOT_ALLOWED",
          "Only GET is supported on /health."
        );
      }
      return jsonResponse(200, {
        ok: true,
        service: "bible-verse-poster-stock-proxy",
        proxyProviders: ["pixabay", "unsplash"],
        directClientProviders: ["openverse"],
      });
    }

    if (pathname === "/stock/search") {
      if (method !== "GET") {
        return jsonError(
          405,
          "METHOD_NOT_ALLOWED",
          "Only GET requests are supported for /stock/search."
        );
      }

      let rateHeaders = {};
      try {
        const rawQuery = queryParamsToObject(url.searchParams);
        const provider = validateProviderParam(rawQuery.provider);

        const rateCheck = checkRateLimit({
          provider,
          request,
          rateLimiter: searchRateLimiter,
        });
        rateHeaders = rateCheck.headers;
        if (!rateCheck.allowed) {
          return rateCheck.response;
        }

        const params = validateSearchParams(provider, rawQuery);

        if (provider === "pixabay") {
          const apiKey = String(env.PIXABAY_API_KEY || "").trim();
          if (!apiKey) {
            return jsonError(
              503,
              "PROVIDER_NOT_CONFIGURED",
              "Pixabay backend API key is not configured in Cloudflare Worker Secrets.",
              rateHeaders
            );
          }

          const upstreamUrl = new URL(PIXABAY_API_URL);
          upstreamUrl.searchParams.set("key", apiKey);
          upstreamUrl.searchParams.set("q", params.query);
          upstreamUrl.searchParams.set("page", String(params.page));
          upstreamUrl.searchParams.set("per_page", String(params.perPage));
          upstreamUrl.searchParams.set("orientation", params.orientation);
          upstreamUrl.searchParams.set("image_type", "photo");
          upstreamUrl.searchParams.set("safesearch", String(params.safeSearchOnly));

          const upstream = await executeUpstreamJsonRequest({
            url: upstreamUrl.toString(),
            headers: { Accept: "application/json" },
            fetchImpl,
            allowedHosts: ["pixabay.com"],
          });

          const normalized = normalizePixabayResponse(upstream.json, params);
          return jsonResponse(200, normalized, {
            ...rateHeaders,
            ...upstream.headers,
          });
        }

        // Unsplash proxied search (Authorization: Client-ID <UNSPLASH_ACCESS_KEY>; never Secret Key)
        const accessKey = String(env.UNSPLASH_ACCESS_KEY || "").trim();
        if (!accessKey) {
          return jsonError(
            503,
            "PROVIDER_NOT_CONFIGURED",
            "Unsplash Access Key is not configured in Cloudflare Worker Secrets.",
            rateHeaders
          );
        }

        const upstreamUrl = new URL(UNSPLASH_SEARCH_API_URL);
        upstreamUrl.searchParams.set("query", params.query);
        upstreamUrl.searchParams.set("page", String(params.page));
        upstreamUrl.searchParams.set("per_page", String(params.perPage));
        upstreamUrl.searchParams.set(
          "content_filter",
          params.safeSearchOnly ? "high" : "low"
        );
        if (params.orientation) {
          upstreamUrl.searchParams.set("orientation", params.orientation);
        }

        const upstream = await executeUpstreamJsonRequest({
          url: upstreamUrl.toString(),
          headers: {
            Accept: "application/json",
            "Accept-Version": "v1",
            Authorization: `Client-ID ${accessKey}`,
          },
          fetchImpl,
          allowedHosts: ["api.unsplash.com"],
        });

        const normalized = normalizeUnsplashResponse(upstream.json, params);
        return jsonResponse(200, normalized, {
          ...rateHeaders,
          ...upstream.headers,
        });
      } catch (err) {
        return handleCaughtError(err, rateHeaders);
      }
    }

    if (pathname === "/stock/unsplash/track-download") {
      if (method !== "GET" && method !== "POST") {
        return jsonError(
          405,
          "METHOD_NOT_ALLOWED",
          "Only GET or POST requests are supported for Unsplash download tracking."
        );
      }

      let rateHeaders = {};
      try {
        const rateCheck = checkRateLimit({
          provider: "unsplash_tracking",
          request,
          rateLimiter: trackingRateLimiter,
        });
        rateHeaders = rateCheck.headers;
        if (!rateCheck.allowed) {
          return rateCheck.response;
        }

        const accessKey = String(env.UNSPLASH_ACCESS_KEY || "").trim();
        if (!accessKey) {
          return jsonError(
            503,
            "PROVIDER_NOT_CONFIGURED",
            "Unsplash Access Key is not configured in Cloudflare Worker Secrets.",
            rateHeaders
          );
        }

        let rawLocation = url.searchParams.get("download_location");
        if (!rawLocation && method === "POST") {
          const contentType = (request.headers.get("content-type") || "").toLowerCase();
          if (contentType.includes("application/json")) {
            let parsedBody;
            try {
              parsedBody = await request.json();
            } catch {
              throw new ValidationError("Request body must be valid JSON.");
            }
            rawLocation = parsedBody?.download_location;
          }
        }

        const validLocation = validateUnsplashDownloadLocation(rawLocation);
        const upstream = await executeUpstreamJsonRequest({
          url: validLocation,
          headers: {
            Accept: "application/json",
            "Accept-Version": "v1",
            Authorization: `Client-ID ${accessKey}`,
          },
          fetchImpl,
          allowedHosts: ["api.unsplash.com"],
        });

        return jsonResponse(
          200,
          {
            tracked: true,
            provider: "unsplash",
          },
          {
            ...rateHeaders,
            ...upstream.headers,
          }
        );
      } catch (err) {
        return handleCaughtError(err, rateHeaders);
      }
    }

    return jsonError(404, "NOT_FOUND", "Unknown stock proxy route.");
  };
}
