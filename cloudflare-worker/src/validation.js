export const MAX_QUERY_LENGTH = 100;
export const MAX_PAGE = 100;

export const PROXY_ALLOWED_PROVIDERS = Object.freeze(["pixabay", "unsplash"]);

export const PROVIDER_BOUNDS = Object.freeze({
  pixabay: Object.freeze({ minPerPage: 3, maxPerPage: 50, defaultPerPage: 20 }),
  unsplash: Object.freeze({ minPerPage: 1, maxPerPage: 30, defaultPerPage: 20 }),
});

const ALLOWED_SEARCH_QUERY_PARAMS = Object.freeze({
  pixabay: new Set([
    "provider",
    "q",
    "query",
    "page",
    "per_page",
    "orientation",
    "safesearch",
    "image_type",
  ]),
  unsplash: new Set([
    "provider",
    "q",
    "query",
    "page",
    "per_page",
    "orientation",
    "content_filter",
    "safesearch",
  ]),
});

export const PIXABAY_ALLOWED_HOSTS = Object.freeze(["pixabay.com", "cdn.pixabay.com"]);
export const UNSPLASH_ALLOWED_HOSTS = Object.freeze([
  "unsplash.com",
  "images.unsplash.com",
  "api.unsplash.com",
  "plus.unsplash.com",
]);

const SENSITIVE_TEXT_REGEX =
  /(key|api_key|apikey|token|access_token|client_id|client_secret|secret|auth|signature|sig)=([^&\s]+)/gi;
const AUTH_SCHEME_REGEX = /(Bearer|Client-ID)\s+[A-Za-z0-9._~+/=-]+/gi;

export class ValidationError extends Error {
  constructor(message, code = "VALIDATION_ERROR", statusCode = 400) {
    super(message);
    this.name = "ValidationError";
    this.code = code;
    this.statusCode = statusCode;
  }
}

export function hasControlChars(value) {
  for (let i = 0; i < value.length; i += 1) {
    const code = value.charCodeAt(i);
    if (code <= 0x1f || code === 0x7f) {
      return true;
    }
  }
  return false;
}

export function redactSensitiveText(value) {
  if (typeof value !== "string" || value.trim().length === 0) {
    return "Request failed";
  }
  return value
    .replace(SENSITIVE_TEXT_REGEX, "$1=[REDACTED]")
    .replace(AUTH_SCHEME_REGEX, "$1 [REDACTED]");
}

export function validateProviderParam(rawProvider) {
  if (typeof rawProvider !== "string" || rawProvider.trim().length === 0) {
    throw new ValidationError(
      "Query parameter 'provider' is required ('pixabay' or 'unsplash').",
      "UNSUPPORTED_PROVIDER",
      400
    );
  }
  const normalized = rawProvider.trim().toLowerCase();
  if (normalized === "openverse") {
    throw new ValidationError(
      "Openverse must use direct public API access on the Android client rather than the stock proxy.",
      "UNSUPPORTED_PROVIDER",
      400
    );
  }
  if (!PROXY_ALLOWED_PROVIDERS.includes(normalized)) {
    throw new ValidationError(
      `Unsupported stock provider '${normalized}'. Allowed providers: pixabay, unsplash.`,
      "UNSUPPORTED_PROVIDER",
      400
    );
  }
  return normalized;
}

export function parseStrictInt(raw, fieldName) {
  if (raw === undefined || raw === null || raw === "") {
    return null;
  }
  const str = String(raw).trim();
  if (!/^-?\d+$/.test(str)) {
    throw new ValidationError(`${fieldName} must be a whole integer.`);
  }
  const parsed = Number.parseInt(str, 10);
  if (!Number.isSafeInteger(parsed)) {
    throw new ValidationError(`${fieldName} is out of numeric bounds.`);
  }
  return parsed;
}

export function parseBooleanFlag(raw, defaultValue, fieldName) {
  if (raw === undefined || raw === null || raw === "") {
    return defaultValue;
  }
  if (typeof raw === "boolean") {
    return raw;
  }
  const normalized = String(raw).trim().toLowerCase();
  if (normalized === "true" || normalized === "1") return true;
  if (normalized === "false" || normalized === "0") return false;
  throw new ValidationError(`${fieldName} must be a boolean.`);
}

export function validateQuery(rawQuery) {
  if (typeof rawQuery !== "string") {
    throw new ValidationError("Search query parameter is required.");
  }
  const trimmed = rawQuery.trim();
  if (trimmed.length === 0) {
    throw new ValidationError("Search query must not be blank.");
  }
  if (trimmed.length > MAX_QUERY_LENGTH) {
    throw new ValidationError(
      `Search query must not exceed ${MAX_QUERY_LENGTH} characters.`
    );
  }
  if (hasControlChars(trimmed)) {
    throw new ValidationError("Search query contains disallowed control characters.");
  }
  return trimmed;
}

export function validateSearchParams(provider, rawParams = {}) {
  const validProvider = validateProviderParam(provider);
  const bounds = PROVIDER_BOUNDS[validProvider];
  const allowedKeys = ALLOWED_SEARCH_QUERY_PARAMS[validProvider];

  for (const key of Object.keys(rawParams)) {
    if (!allowedKeys.has(key)) {
      throw new ValidationError(
        `Unexpected query parameter '${key}' for ${validProvider}.`
      );
    }
  }

  if (validProvider === "pixabay" && rawParams.image_type !== undefined) {
    const imageType = String(rawParams.image_type).trim().toLowerCase();
    if (imageType !== "" && imageType !== "photo") {
      throw new ValidationError("Pixabay image_type must be 'photo'.");
    }
  }

  const rawQuery = rawParams.q !== undefined ? rawParams.q : rawParams.query;
  const query = validateQuery(rawQuery);

  const pageRaw = parseStrictInt(rawParams.page, "page");
  const page = pageRaw === null ? 1 : pageRaw;
  if (page < 1 || page > MAX_PAGE) {
    throw new ValidationError(`page must be between 1 and ${MAX_PAGE}.`);
  }

  const perPageRaw = parseStrictInt(rawParams.per_page, "per_page");
  const perPage = perPageRaw === null ? bounds.defaultPerPage : perPageRaw;
  if (perPage < bounds.minPerPage || perPage > bounds.maxPerPage) {
    throw new ValidationError(
      `${validProvider} per_page must be between ${bounds.minPerPage} and ${bounds.maxPerPage}.`
    );
  }

  const orientation = normalizeOrientationForProvider(
    validProvider,
    rawParams.orientation
  );

  let safeSearchOnly = true;
  if (validProvider === "unsplash" && rawParams.content_filter !== undefined) {
    const cf = String(rawParams.content_filter).trim().toLowerCase();
    if (cf === "high") safeSearchOnly = true;
    else if (cf === "low") safeSearchOnly = false;
    else {
      throw new ValidationError(
        "Unsplash content_filter must be 'high' or 'low'."
      );
    }
  } else if (rawParams.safesearch !== undefined) {
    safeSearchOnly = parseBooleanFlag(rawParams.safesearch, true, "safesearch");
  }

  return {
    provider: validProvider,
    query,
    page,
    perPage,
    orientation,
    safeSearchOnly,
  };
}

export function normalizeOrientationForProvider(provider, rawOrientation) {
  if (
    rawOrientation === undefined ||
    rawOrientation === null ||
    String(rawOrientation).trim() === ""
  ) {
    return provider === "pixabay" ? "all" : null;
  }
  const value = String(rawOrientation).trim().toLowerCase();
  if (provider === "pixabay") {
    switch (value) {
      case "all":
      case "any":
      case "square":
        return "all";
      case "vertical":
      case "portrait":
        return "vertical";
      case "horizontal":
      case "landscape":
        return "horizontal";
      default:
        throw new ValidationError("Invalid orientation parameter for Pixabay.");
    }
  }
  if (provider === "unsplash") {
    switch (value) {
      case "any":
      case "all":
        return null;
      case "portrait":
        return "portrait";
      case "landscape":
        return "landscape";
      case "squarish":
      case "square":
        return "squarish";
      default:
        throw new ValidationError("Invalid orientation parameter for Unsplash.");
    }
  }
  throw new ValidationError("Unsupported provider.");
}

function isDisallowedIpv4Tuple(b0, b1, b2) {
  return (
    b0 === 0 ||
    b0 === 10 ||
    (b0 === 100 && (b1 & 0xc0) === 64) ||
    b0 === 127 ||
    (b0 === 169 && b1 === 254) ||
    (b0 === 172 && b1 >= 16 && b1 <= 31) ||
    (b0 === 192 && b1 === 0 && b2 === 0) ||
    (b0 === 192 && b1 === 0 && b2 === 2) ||
    (b0 === 192 && b1 === 168) ||
    (b0 === 198 && (b1 === 18 || b1 === 19)) ||
    b0 >= 224
  );
}

function isCanonicalIpv4(str) {
  const parts = str.split(".");
  if (parts.length !== 4) return false;
  for (const part of parts) {
    if (!/^\d{1,3}$/.test(part)) return false;
    if (part.length > 1 && part.startsWith("0")) return false;
    const n = Number(part);
    if (n < 0 || n > 255) return false;
  }
  return true;
}

function isDisallowedIpAddress(rawIp) {
  const clean = rawIp.replace(/^\[|\]$/g, "").toLowerCase();
  if (isCanonicalIpv4(clean)) {
    const [b0, b1, b2] = clean.split(".").map((n) => Number.parseInt(n, 10));
    return isDisallowedIpv4Tuple(b0, b1, b2);
  }

  // IPv6 check without relying on Node-only net.isIP()
  if (clean.includes(":")) {
    if (!/^[0-9a-f:.]+$/.test(clean)) return true;
    if (clean === "::" || clean === "::1") return true;
    const mappedMatch = clean.match(/^(?:0*:)*:(?:ffff:)?(\d+\.\d+\.\d+\.\d+)$/i);
    if (mappedMatch) {
      return isDisallowedIpAddress(mappedMatch[1]);
    }
    const firstSegment = clean.split(":")[0] || "0";
    if (firstSegment.length > 4) return true;
    const firstWord = Number.parseInt(firstSegment, 16);
    if (Number.isNaN(firstWord)) return true;
    // fc00::/7 ULA, fe80::/10 link-local, fec0::/10 site-local, ff00::/8 multicast
    if ((firstWord & 0xfe00) === 0xfc00) return true;
    if ((firstWord & 0xffc0) === 0xfe80) return true;
    if ((firstWord & 0xffc0) === 0xfec0) return true;
    if ((firstWord & 0xff00) === 0xff00) return true;
    // NAT64 64:ff9b::/96 or 6to4 2002::/16 or loopback prefix
    if (clean.startsWith("64:ff9b:") || clean.startsWith("2002:")) return true;
    if (/^(?:0+:)+0*1$/.test(clean)) return true;
    return false;
  }

  return true;
}

function isDisallowedHostname(rawHost) {
  const host = rawHost.trim().replace(/\.+$/, "").toLowerCase();
  if (!host) return true;
  if (
    host === "localhost" ||
    host.endsWith(".localhost") ||
    host.endsWith(".local") ||
    host.endsWith(".internal") ||
    host.endsWith(".home.arpa") ||
    host === "metadata.google.internal" ||
    host === "169.254.169.254"
  ) {
    return true;
  }
  if (host.includes("%")) return true;

  if (host.startsWith("[") || host.endsWith("]")) {
    return isDisallowedIpAddress(host);
  }
  if (host.includes(":")) {
    return true;
  }

  const labels = host.split(".");
  const allNumeric = labels.every((lbl) => /^(0x[0-9a-f]+|\d+)$/i.test(lbl));
  if (allNumeric) {
    if (!isCanonicalIpv4(host)) return true;
    return isDisallowedIpAddress(host);
  }

  return false;
}

export function sanitizePublicHttpsUrl(rawUrl, allowedHostSuffixes = null) {
  if (typeof rawUrl !== "string") return null;
  const trimmed = rawUrl.trim();
  if (!trimmed || trimmed.length > 2048) return null;
  if (trimmed.includes("\\") || hasControlChars(trimmed)) return null;

  let parsed;
  try {
    parsed = new URL(trimmed);
  } catch {
    return null;
  }

  if (parsed.protocol !== "https:") return null;
  if (parsed.username || parsed.password) return null;
  if (parsed.port && parsed.port !== "443") return null;

  const host = parsed.hostname.replace(/\.+$/, "").toLowerCase();
  if (isDisallowedHostname(host)) return null;

  if (Array.isArray(allowedHostSuffixes) && allowedHostSuffixes.length > 0) {
    const matched = allowedHostSuffixes.some((suffix) => {
      const clean = suffix.toLowerCase().replace(/\.+$/, "");
      return host === clean || host.endsWith(`.${clean}`);
    });
    if (!matched) return null;
  }

  return parsed.toString();
}

export function validateUnsplashDownloadLocation(rawUrl) {
  const sanitized = sanitizePublicHttpsUrl(rawUrl, ["api.unsplash.com"]);
  if (!sanitized) {
    throw new ValidationError(
      "download_location must be a valid https://api.unsplash.com URL."
    );
  }
  const parsed = new URL(sanitized);
  if (parsed.hostname.toLowerCase() !== "api.unsplash.com") {
    throw new ValidationError(
      "download_location host must be api.unsplash.com."
    );
  }
  if (!/^\/photos\/[A-Za-z0-9_-]{1,64}\/download\/?$/.test(parsed.pathname)) {
    throw new ValidationError(
      "download_location path must match /photos/<id>/download."
    );
  }
  return parsed.toString();
}
