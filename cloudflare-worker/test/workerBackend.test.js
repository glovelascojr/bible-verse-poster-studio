import test from "node:test";
import assert from "node:assert/strict";

import worker from "../src/index.js";
import { createWorkerHandler } from "../src/handlers.js";
import { InMemoryRateLimiter } from "../src/rateLimiter.js";

function makeRequest(pathAndQuery, { method = "GET", headers = {}, body = undefined } = {}) {
  const reqHeaders = new Headers({
    "cf-connecting-ip": "203.0.113.42",
    ...headers,
  });
  return new Request(`https://stock-proxy.example.workers.dev${pathAndQuery}`, {
    method,
    headers: reqHeaders,
    body,
  });
}

function createMockFetchResponse({
  status = 200,
  jsonPayload = {},
  textPayload = null,
  headers = {},
} = {}) {
  const rawBody =
    textPayload !== null ? textPayload : JSON.stringify(jsonPayload);
  return new Response(rawBody, {
    status,
    headers: {
      "Content-Type": "application/json",
      ...headers,
    },
  });
}

test("worker rejects Openverse on proxy and rejects unknown providers or routes cleanly", async () => {
  const handler = createWorkerHandler({
    fetchImpl: async () => {
      throw new Error("Upstream fetch must not run for rejected providers");
    },
  });

  const env = {
    PIXABAY_API_KEY: "px-test-secret",
    UNSPLASH_ACCESS_KEY: "un-test-secret",
  };

  for (const badProvider of ["openverse", "pexels", "wikimedia", ""]) {
    const res = await handler(
      makeRequest(`/stock/search?provider=${encodeURIComponent(badProvider)}&q=cross`),
      env
    );
    assert.equal(res.status, 400);
    const body = await res.json();
    assert.equal(body.error.code, "UNSUPPORTED_PROVIDER");
    assert.equal(res.headers.get("cache-control"), "no-store");
    assert.equal(res.headers.get("x-content-type-options"), "nosniff");
    assert.equal(res.headers.get("referrer-policy"), "no-referrer");
  }

  const missingProvider = await handler(makeRequest("/stock/search?q=cross"), env);
  assert.equal(missingProvider.status, 400);

  const notFound = await handler(makeRequest("/unknown/route"), env);
  assert.equal(notFound.status, 404);

  const wrongMethod = await handler(
    makeRequest("/stock/search?provider=pixabay&q=cross", { method: "POST" }),
    env
  );
  assert.equal(wrongMethod.status, 405);

  const healthRes = await worker.fetch(makeRequest("/health"), env, {});
  assert.equal(healthRes.status, 200);
  const healthBody = await healthRes.json();
  assert.equal(healthBody.ok, true);
  assert.deepEqual(healthBody.proxyProviders, ["pixabay", "unsplash"]);
  assert.equal(JSON.stringify(healthBody).includes("px-test-secret"), false);
  assert.equal(JSON.stringify(healthBody).includes("un-test-secret"), false);
});

test("search endpoint validates parameters, bounds, and rejects unexpected query parameters", async () => {
  let fetchCalled = false;
  const handler = createWorkerHandler({
    fetchImpl: async () => {
      fetchCalled = true;
      return createMockFetchResponse();
    },
  });
  const env = {
    PIXABAY_API_KEY: "px-test-secret",
    UNSPLASH_ACCESS_KEY: "un-test-secret",
  };

  const invalidCases = [
    "/stock/search?provider=pixabay&q=%20%20%20",
    `/stock/search?provider=pixabay&q=${"a".repeat(101)}`,
    "/stock/search?provider=pixabay&q=cross%0Ascript",
    "/stock/search?provider=pixabay&q=cross&page=0",
    "/stock/search?provider=pixabay&q=cross&page=101",
    "/stock/search?provider=pixabay&q=cross&per_page=2",
    "/stock/search?provider=pixabay&q=cross&per_page=51",
    "/stock/search?provider=pixabay&q=cross&orientation=diagonal",
    "/stock/search?provider=pixabay&q=cross&key=injected",
    "/stock/search?provider=unsplash&query=light&per_page=31",
    "/stock/search?provider=unsplash&query=light&content_filter=medium",
    "/stock/search?provider=unsplash&query=light&url=https://127.0.0.1",
  ];

  for (const path of invalidCases) {
    const res = await handler(makeRequest(path), env);
    assert.equal(res.status, 400, `Expected 400 for ${path}`);
    const body = await res.json();
    assert.equal(body.error.code, "VALIDATION_ERROR");
  }
  assert.equal(fetchCalled, false);
});

test("Pixabay search attaches Worker secret server-side, normalizes metadata, and strips disallowed hosts", async () => {
  let seenUrl = "";
  const handler = createWorkerHandler({
    fetchImpl: async (url) => {
      seenUrl = url;
      return createMockFetchResponse({
        headers: { "X-RateLimit-Remaining": "99", "X-RateLimit-Reset": "60" },
        jsonPayload: {
          total: 500,
          totalHits: 120,
          hits: [
            {
              id: 777,
              pageURL: "https://pixabay.com/photos/sunrise-777/",
              type: "photo",
              tags: "sunrise, sky, hope",
              previewURL: "https://cdn.pixabay.com/photo/2020/01/01/sunrise_150.jpg",
              webformatURL: "https://pixabay.com/get/sunrise_640.jpg",
              largeImageURL: "https://pixabay.com/get/sunrise_1280.jpg",
              imageWidth: 1920,
              imageHeight: 1280,
              user: "Maria",
            },
            {
              id: 888,
              pageURL: "https://evil.example.org/spoofed",
              previewURL: "https://evil.example.org/bad.jpg",
              imageWidth: 800,
              imageHeight: 600,
              user: "Attacker",
            },
          ],
        },
      });
    },
  });

  const res = await handler(
    makeRequest("/stock/search?provider=pixabay&q=sunrise&page=1&per_page=20&orientation=portrait"),
    { PIXABAY_API_KEY: "pixabay-worker-secret" }
  );

  assert.equal(res.status, 200);
  const parsedUrl = new URL(seenUrl);
  assert.equal(parsedUrl.origin + parsedUrl.pathname, "https://pixabay.com/api/");
  assert.equal(parsedUrl.searchParams.get("key"), "pixabay-worker-secret");
  assert.equal(parsedUrl.searchParams.get("orientation"), "vertical");
  assert.equal(parsedUrl.searchParams.get("safesearch"), "true");

  const body = await res.json();
  assert.equal(body.normalized, true);
  assert.equal(body.provider, "pixabay");
  assert.equal(body.items.length, 1);
  assert.equal(body.items[0].id, "777");
  assert.equal(body.items[0].creator, "Maria");
  assert.equal(body.items[0].licenseName, "Pixabay Content License");
  assert.equal(body.items[0].allowsStandaloneRedistribution, false);
  assert.equal(body.items[0].allowsPosterWorkspaceUse, false);
  assert.equal(JSON.stringify(body).includes("pixabay-worker-secret"), false);
});

test("Unsplash search enforces Client-ID header, UTM params, and preserves valid download_location", async () => {
  let seenHeaders = {};
  let seenUrl = "";
  const handler = createWorkerHandler({
    fetchImpl: async (url, init) => {
      seenUrl = url;
      seenHeaders = init.headers;
      return createMockFetchResponse({
        jsonPayload: {
          total: 2,
          total_pages: 1,
          results: [
            {
              id: "u-photo-1",
              width: 2400,
              height: 3600,
              color: "#AABBCC",
              description: "Chapel morning light",
              urls: {
                small: "https://images.unsplash.com/photo-1?w=400",
                regular: "https://images.unsplash.com/photo-1?w=1080",
                full: "https://images.unsplash.com/photo-1",
              },
              links: {
                html: "https://unsplash.com/photos/u-photo-1",
                download_location: "https://api.unsplash.com/photos/u-photo-1/download?ixid=abc",
              },
              user: {
                name: "Juan Dela Cruz",
                links: { html: "https://unsplash.com/@juan" },
              },
              tags: [{ title: "chapel" }, { title: "prayer" }],
            },
            {
              id: "u-photo-spoof",
              width: 1000,
              height: 1000,
              urls: {
                small: "https://images.unsplash.com/photo-2?w=400",
                regular: "https://images.unsplash.com/photo-2?w=1080",
              },
              links: {
                html: "https://unsplash.com/photos/u-photo-spoof",
                download_location: "https://127.0.0.1/photos/u-photo-spoof/download",
              },
              user: { name: "Bad" },
            },
          ],
        },
      });
    },
  });

  const res = await handler(
    makeRequest("/stock/search?provider=unsplash&query=chapel&page=1&per_page=10&orientation=portrait"),
    { UNSPLASH_ACCESS_KEY: "unsplash-worker-secret" }
  );

  assert.equal(res.status, 200);
  assert.equal(seenHeaders.Authorization, "Client-ID unsplash-worker-secret");
  assert.equal(seenHeaders["Accept-Version"], "v1");
  assert.equal(new URL(seenUrl).searchParams.get("content_filter"), "high");

  const body = await res.json();
  assert.equal(body.normalized, true);
  assert.equal(body.provider, "unsplash");
  assert.equal(body.items.length, 1);
  const item = body.items[0];
  assert.equal(item.id, "u-photo-1");
  assert.equal(item.creator, "Juan Dela Cruz");
  assert.equal(item.licenseName, "Unsplash License");
  assert.equal(item.requiresDownloadTracking, true);
  assert.equal(
    item.downloadTrackingEndpoint,
    "https://api.unsplash.com/photos/u-photo-1/download?ixid=abc"
  );
  assert.ok(item.sourceUrl.includes("utm_source=bible_verse_poster_studio"));
  assert.ok(item.creatorUrl.includes("utm_medium=referral"));
  assert.equal(JSON.stringify(body).includes("unsplash-worker-secret"), false);
});

test("Unsplash download tracking blocks SSRF targets and supports GET and POST on api.unsplash.com", async () => {
  const fetchedUrls = [];
  const handler = createWorkerHandler({
    fetchImpl: async (url) => {
      fetchedUrls.push(url);
      return createMockFetchResponse({
        jsonPayload: { url: "https://images.unsplash.com/done" },
      });
    },
  });
  const env = { UNSPLASH_ACCESS_KEY: "unsplash-worker-secret" };

  const ssrfTargets = [
    "http://api.unsplash.com/photos/abc/download",
    "https://127.0.0.1/photos/abc/download",
    "https://169.254.169.254/latest/meta-data",
    "https://metadata.google.internal/computeMetadata/v1/",
    "https://[::1]/photos/abc/download",
    "https://evil.com/photos/abc/download",
    "https://api.unsplash.com/users/test/likes",
    "https://api.unsplash.com:8443/photos/abc/download",
    "https://user:pass@api.unsplash.com/photos/abc/download",
  ];

  for (const target of ssrfTargets) {
    const res = await handler(
      makeRequest(
        `/stock/unsplash/track-download?download_location=${encodeURIComponent(target)}`
      ),
      env
    );
    assert.equal(res.status, 400, `Expected SSRF block for ${target}`);
  }
  assert.equal(fetchedUrls.length, 0);

  const validGet = await handler(
    makeRequest(
      `/stock/unsplash/track-download?download_location=${encodeURIComponent(
        "https://api.unsplash.com/photos/photo_99/download?ixid=xyz"
      )}`
    ),
    env
  );
  assert.equal(validGet.status, 200);
  const getJson = await validGet.json();
  assert.equal(getJson.tracked, true);
  assert.equal(
    fetchedUrls[0],
    "https://api.unsplash.com/photos/photo_99/download?ixid=xyz"
  );

  const validPost = await handler(
    makeRequest("/stock/unsplash/track-download", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({
        download_location: "https://api.unsplash.com/photos/photo_100/download?ixid=post",
      }),
    }),
    env
  );
  assert.equal(validPost.status, 200);
  assert.equal(
    fetchedUrls[1],
    "https://api.unsplash.com/photos/photo_100/download?ixid=post"
  );
});

test("missing Worker secrets, per-isolate rate limiting, timeouts, redirects, oversize payloads, and auth errors fail safely", async () => {
  // 1. Missing secrets -> 503
  const baseHandler = createWorkerHandler();
  const missingPixabay = await baseHandler(
    makeRequest("/stock/search?provider=pixabay&q=olive"),
    {}
  );
  assert.equal(missingPixabay.status, 503);
  const missingUnsplash = await baseHandler(
    makeRequest("/stock/search?provider=unsplash&query=olive"),
    {}
  );
  assert.equal(missingUnsplash.status, 503);

  // 2. Per-isolate rate limit -> 429 + Retry-After
  const tightLimiter = new InMemoryRateLimiter({ windowMs: 60_000, maxRequests: 1, maxBuckets: 2 });
  const limitedHandler = createWorkerHandler({
    searchRateLimiter: tightLimiter,
    fetchImpl: async () =>
      createMockFetchResponse({ jsonPayload: { total: 0, totalHits: 0, hits: [] } }),
  });

  const first = await limitedHandler(
    makeRequest("/stock/search?provider=pixabay&q=olive"),
    { PIXABAY_API_KEY: "px-key" }
  );
  assert.equal(first.status, 200);

  const second = await limitedHandler(
    makeRequest("/stock/search?provider=pixabay&q=olive"),
    { PIXABAY_API_KEY: "px-key" }
  );
  assert.equal(second.status, 429);
  const secondBody = await second.json();
  assert.equal(secondBody.error.code, "PROXY_RATE_LIMITED");
  assert.ok(Number(second.headers.get("retry-after")) >= 1);

  // Bounded LRU eviction works
  tightLimiter.consume("pixabay:ip-a");
  tightLimiter.consume("pixabay:ip-b");
  assert.equal(tightLimiter.buckets.size, 2);

  // 3. Upstream timeout -> 504 without leaking secrets
  const timeoutHandler = createWorkerHandler({
    fetchImpl: async () => {
      const err = new Error("timed out calling key=px-super-secret");
      err.name = "TimeoutError";
      throw err;
    },
  });
  const timeoutRes = await timeoutHandler(
    makeRequest("/stock/search?provider=pixabay&q=dove"),
    { PIXABAY_API_KEY: "px-super-secret" }
  );
  assert.equal(timeoutRes.status, 504);
  const timeoutJson = await timeoutRes.json();
  assert.equal(timeoutJson.error.code, "UPSTREAM_TIMEOUT");
  assert.equal(JSON.stringify(timeoutJson).includes("px-super-secret"), false);

  // 4. Upstream redirect -> 502
  const redirectHandler = createWorkerHandler({
    fetchImpl: async () =>
      new Response(null, { status: 302, headers: { Location: "https://evil.example/redirect" } }),
  });
  const redirectRes = await redirectHandler(
    makeRequest("/stock/search?provider=unsplash&query=dove"),
    { UNSPLASH_ACCESS_KEY: "un-secret" }
  );
  assert.equal(redirectRes.status, 502);
  assert.equal((await redirectRes.json()).error.code, "UPSTREAM_REDIRECT_BLOCKED");

  // 5. Upstream 401 -> 503 safe error without leaking Access Key
  const authFailHandler = createWorkerHandler({
    fetchImpl: async () =>
      createMockFetchResponse({ status: 401, jsonPayload: { errors: ["OAuth error"] } }),
  });
  const authFailRes = await authFailHandler(
    makeRequest("/stock/search?provider=unsplash&query=dove"),
    { UNSPLASH_ACCESS_KEY: "un-secret-401" }
  );
  assert.equal(authFailRes.status, 503);
  assert.equal(JSON.stringify(await authFailRes.json()).includes("un-secret-401"), false);

  // 6. Upstream oversize response -> 502 UPSTREAM_PAYLOAD_TOO_LARGE
  const oversizeHandler = createWorkerHandler({
    fetchImpl: async () =>
      createMockFetchResponse({
        status: 200,
        headers: { "Content-Length": String(2 * 1024 * 1024) },
        textPayload: "{}",
      }),
  });
  const oversizeRes = await oversizeHandler(
    makeRequest("/stock/search?provider=pixabay&q=dove"),
    { PIXABAY_API_KEY: "px-key" }
  );
  assert.equal(oversizeRes.status, 502);
  assert.equal((await oversizeRes.json()).error.code, "UPSTREAM_PAYLOAD_TOO_LARGE");

  // 7. Upstream invalid JSON -> 502
  const badJsonHandler = createWorkerHandler({
    fetchImpl: async () =>
      createMockFetchResponse({ status: 200, textPayload: "{not-json" }),
  });
  const badJsonRes = await badJsonHandler(
    makeRequest("/stock/search?provider=pixabay&q=dove"),
    { PIXABAY_API_KEY: "px-key" }
  );
  assert.equal(badJsonRes.status, 502);
  assert.equal((await badJsonRes.json()).error.code, "UPSTREAM_INVALID_JSON");
});
