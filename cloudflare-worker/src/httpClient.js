import { redactSensitiveText, sanitizePublicHttpsUrl } from "./validation.js";

export const DEFAULT_TIMEOUT_MS = 8000;
export const DEFAULT_MAX_RESPONSE_BYTES = 1_572_864; // 1.5 MiB

const textDecoder = new TextDecoder("utf-8", { fatal: false });
const textEncoder = new TextEncoder();

export class UpstreamHttpError extends Error {
  constructor(statusCode, code, safeMessage, headers = {}) {
    super(safeMessage);
    this.name = "UpstreamHttpError";
    this.statusCode = statusCode;
    this.code = code;
    this.headers = headers;
  }
}

function concatUint8Arrays(chunks, totalBytes) {
  const merged = new Uint8Array(totalBytes);
  let offset = 0;
  for (const chunk of chunks) {
    merged.set(chunk, offset);
    offset += chunk.byteLength;
  }
  return merged;
}

async function readResponseTextBounded(response, maxBytes) {
  const declaredLength = Number(response.headers?.get?.("content-length") || 0);
  if (Number.isFinite(declaredLength) && declaredLength > maxBytes) {
    throw new UpstreamHttpError(
      502,
      "UPSTREAM_PAYLOAD_TOO_LARGE",
      "Upstream stock provider response exceeded maximum allowed size."
    );
  }

  if (response.body && typeof response.body.getReader === "function") {
    const reader = response.body.getReader();
    const chunks = [];
    let totalBytes = 0;
    try {
      while (true) {
        const { done, value } = await reader.read();
        if (done) break;
        if (value) {
          const bytes =
            value instanceof Uint8Array
              ? value
              : new Uint8Array(value.buffer, value.byteOffset, value.byteLength);
          totalBytes += bytes.byteLength;
          if (totalBytes > maxBytes) {
            await reader.cancel().catch(() => {});
            throw new UpstreamHttpError(
              502,
              "UPSTREAM_PAYLOAD_TOO_LARGE",
              "Upstream stock provider response exceeded maximum allowed size."
            );
          }
          chunks.push(bytes);
        }
      }
      return textDecoder.decode(concatUint8Arrays(chunks, totalBytes));
    } finally {
      reader.releaseLock();
    }
  }

  const text = await response.text();
  if (textEncoder.encode(text).byteLength > maxBytes) {
    throw new UpstreamHttpError(
      502,
      "UPSTREAM_PAYLOAD_TOO_LARGE",
      "Upstream stock provider response exceeded maximum allowed size."
    );
  }
  return text;
}

function extractSafeRateHeaders(response) {
  const safe = {};
  if (!response?.headers?.get) return safe;
  for (const name of [
    "retry-after",
    "x-ratelimit-limit",
    "x-ratelimit-remaining",
    "x-ratelimit-reset",
  ]) {
    const val = response.headers.get(name);
    if (val && String(val).trim().length > 0) {
      safe[name] = String(val).trim();
    }
  }
  return safe;
}

export async function executeUpstreamJsonRequest({
  url,
  headers = {},
  fetchImpl = globalThis.fetch,
  timeoutMs = DEFAULT_TIMEOUT_MS,
  maxBytes = DEFAULT_MAX_RESPONSE_BYTES,
  allowedHosts = null,
}) {
  const safeUrl = sanitizePublicHttpsUrl(url, allowedHosts);
  if (!safeUrl) {
    throw new UpstreamHttpError(
      400,
      "DISALLOWED_UPSTREAM_URL",
      "Upstream request URL failed HTTPS and host safety validation."
    );
  }

  let response;
  try {
    response = await fetchImpl(safeUrl, {
      method: "GET",
      headers,
      redirect: "manual",
      signal: AbortSignal.timeout(timeoutMs),
    });
  } catch (err) {
    if (
      err?.name === "TimeoutError" ||
      err?.name === "AbortError" ||
      String(err?.code || "").toUpperCase() === "ABORT_ERR"
    ) {
      throw new UpstreamHttpError(
        504,
        "UPSTREAM_TIMEOUT",
        "Stock provider request timed out."
      );
    }
    throw new UpstreamHttpError(
      502,
      "UPSTREAM_NETWORK_ERROR",
      redactSensitiveText(err?.message || "Failed to contact stock provider.")
    );
  }

  if (response.status >= 300 && response.status < 400) {
    throw new UpstreamHttpError(
      502,
      "UPSTREAM_REDIRECT_BLOCKED",
      "Upstream stock provider attempted an unsupported redirect."
    );
  }

  const rateHeaders = extractSafeRateHeaders(response);
  const bodyText = await readResponseTextBounded(response, maxBytes);

  if (response.status === 429) {
    throw new UpstreamHttpError(
      429,
      "UPSTREAM_RATE_LIMITED",
      "Stock provider rate limit reached. Please retry shortly.",
      rateHeaders
    );
  }

  if (response.status === 401 || response.status === 403) {
    throw new UpstreamHttpError(
      503,
      "PROVIDER_CREDENTIALS_REJECTED",
      "Stock provider backend authorization is invalid or inactive."
    );
  }

  if (response.status === 400) {
    const cleanHint = redactSensitiveText(bodyText.slice(0, 180));
    if (
      /invalid or missing key/i.test(cleanHint) ||
      /api key/i.test(cleanHint)
    ) {
      throw new UpstreamHttpError(
        503,
        "PROVIDER_CREDENTIALS_REJECTED",
        "Stock provider backend API key is missing or invalid."
      );
    }
    throw new UpstreamHttpError(
      400,
      "UPSTREAM_BAD_REQUEST",
      "Stock provider rejected the search parameters."
    );
  }

  if (response.status === 404) {
    throw new UpstreamHttpError(
      404,
      "UPSTREAM_NOT_FOUND",
      "Requested stock provider resource was not found."
    );
  }

  if (!response.ok) {
    throw new UpstreamHttpError(
      502,
      "UPSTREAM_ERROR",
      `Stock provider service error (HTTP ${response.status}).`
    );
  }

  let parsedJson;
  try {
    parsedJson = JSON.parse(bodyText);
  } catch {
    throw new UpstreamHttpError(
      502,
      "UPSTREAM_INVALID_JSON",
      "Received invalid JSON payload from stock provider."
    );
  }

  return {
    statusCode: response.status,
    json: parsedJson,
    headers: rateHeaders,
  };
}
