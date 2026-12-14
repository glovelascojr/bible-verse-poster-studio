import {
  PIXABAY_ALLOWED_HOSTS,
  UNSPLASH_ALLOWED_HOSTS,
  sanitizePublicHttpsUrl,
  validateUnsplashDownloadLocation,
} from "./validation.js";

export const SCHEMA_VERSION = "1.0";
export const DEFAULT_UTM_SOURCE = "bible_verse_poster_studio";
const UTM_MEDIUM = "referral";

function cleanString(value) {
  if (typeof value !== "string") return null;
  const trimmed = value.trim();
  return trimmed.length > 0 ? trimmed : null;
}

function positiveIntOrNull(value) {
  if (typeof value !== "number" || !Number.isFinite(value)) return null;
  const rounded = Math.trunc(value);
  return rounded > 0 ? rounded : null;
}

function appendUnsplashUtm(validUrl, utmSource = DEFAULT_UTM_SOURCE) {
  try {
    const parsed = new URL(validUrl);
    if (!parsed.searchParams.has("utm_source")) {
      parsed.searchParams.set("utm_source", utmSource);
    }
    if (!parsed.searchParams.has("utm_medium")) {
      parsed.searchParams.set("utm_medium", UTM_MEDIUM);
    }
    return parsed.toString();
  } catch {
    return validUrl;
  }
}

export function normalizePixabayResponse(rawJson, params) {
  if (!rawJson || typeof rawJson !== "object" || !Array.isArray(rawJson.hits)) {
    throw new Error("Missing Pixabay hits array.");
  }

  const items = [];
  for (const hit of rawJson.hits) {
    if (!hit || typeof hit !== "object") continue;
    const id = hit.id !== undefined && hit.id !== null ? String(hit.id).trim() : "";
    if (!id || Number(id) <= 0) continue;

    const thumbnailUrl = sanitizePublicHttpsUrl(
      hit.previewURL,
      PIXABAY_ALLOWED_HOSTS
    );
    if (!thumbnailUrl) continue;

    const regularUrl = sanitizePublicHttpsUrl(
      hit.webformatURL,
      PIXABAY_ALLOWED_HOSTS
    );
    const downloadUrl = sanitizePublicHttpsUrl(
      hit.largeImageURL,
      PIXABAY_ALLOWED_HOSTS
    );
    const sourceUrl = sanitizePublicHttpsUrl(hit.pageURL, PIXABAY_ALLOWED_HOSTS);

    const width =
      positiveIntOrNull(hit.imageWidth) ||
      positiveIntOrNull(hit.webformatWidth) ||
      positiveIntOrNull(hit.previewWidth);
    const height =
      positiveIntOrNull(hit.imageHeight) ||
      positiveIntOrNull(hit.webformatHeight) ||
      positiveIntOrNull(hit.previewHeight);
    if (!width || !height) continue;

    const tags = Array.isArray(hit.tags)
      ? hit.tags.map((t) => cleanString(String(t))).filter(Boolean)
      : typeof hit.tags === "string"
        ? hit.tags
            .split(",")
            .map((t) => t.trim())
            .filter(Boolean)
        : [];

    const creator = cleanString(hit.user);
    const attributionText = creator
      ? `Image by ${creator} from Pixabay`
      : "Image from Pixabay";

    items.push({
      id,
      provider: "pixabay",
      title: tags.length > 0 ? tags.join(", ") : cleanString(hit.type) || null,
      imageUrl: regularUrl || thumbnailUrl,
      thumbnailUrl,
      regularUrl,
      downloadUrl,
      sourceUrl,
      creator,
      creatorUrl: null,
      width,
      height,
      dominantColorHex: null,
      tags: [...new Set(tags)],
      licenseName: "Pixabay Content License",
      licenseUrl: "https://pixabay.com/service/license-summary/",
      requiresAttribution: true,
      attributionText,
      attributionNotice: "Credit the Pixabay creator and source page where displayed.",
      allowsCommercialUse: true,
      allowsStandaloneRedistribution: false,
      allowsPosterWorkspaceUse: false,
      requiresDownloadTracking: false,
      downloadTrackingEndpoint: null,
    });
  }

  const accessibleTotal =
    typeof rawJson.totalHits === "number" && rawJson.totalHits >= 0
      ? Math.trunc(rawJson.totalHits)
      : typeof rawJson.total === "number" && rawJson.total >= 0
        ? Math.trunc(rawJson.total)
        : items.length;
  const totalPages =
    accessibleTotal === 0 ? 0 : Math.ceil(accessibleTotal / params.perPage);

  return {
    normalized: true,
    schemaVersion: SCHEMA_VERSION,
    provider: "pixabay",
    query: params.query,
    page: params.page,
    perPage: params.perPage,
    totalHits: accessibleTotal,
    totalPages,
    hasNextPage: items.length > 0 && params.page < totalPages,
    attributionNotice:
      "Credit Pixabay creators and source links; preview with 24h response caching.",
    items,
  };
}

export function normalizeUnsplashResponse(
  rawJson,
  params,
  utmSource = DEFAULT_UTM_SOURCE
) {
  if (!rawJson || typeof rawJson !== "object" || !Array.isArray(rawJson.results)) {
    throw new Error("Missing Unsplash results array.");
  }

  const items = [];
  for (const photo of rawJson.results) {
    if (!photo || typeof photo !== "object") continue;
    const id = cleanString(photo.id);
    const width = positiveIntOrNull(photo.width);
    const height = positiveIntOrNull(photo.height);
    if (!id || !width || !height) continue;

    const urls = photo.urls || {};
    const smallUrl = sanitizePublicHttpsUrl(urls.small, UNSPLASH_ALLOWED_HOSTS);
    const thumbUrl = sanitizePublicHttpsUrl(urls.thumb, UNSPLASH_ALLOWED_HOSTS);
    const regularUrl = sanitizePublicHttpsUrl(urls.regular, UNSPLASH_ALLOWED_HOSTS);
    const fullUrl = sanitizePublicHttpsUrl(urls.full, UNSPLASH_ALLOWED_HOSTS);
    const rawUrl = sanitizePublicHttpsUrl(urls.raw, UNSPLASH_ALLOWED_HOSTS);

    const thumbnailUrl = smallUrl || thumbUrl || regularUrl;
    if (!thumbnailUrl) continue;
    const bestRegularUrl = regularUrl || smallUrl || fullUrl;
    const downloadUrl = fullUrl || regularUrl || rawUrl;

    let downloadTrackingEndpoint;
    try {
      downloadTrackingEndpoint = validateUnsplashDownloadLocation(
        photo.links?.download_location
      );
    } catch {
      continue;
    }

    const assetSet = new Set(
      [thumbnailUrl, bestRegularUrl, downloadUrl].filter(Boolean)
    );
    if (assetSet.has(downloadTrackingEndpoint)) continue;

    const rawSourceUrl = sanitizePublicHttpsUrl(
      photo.links?.html,
      UNSPLASH_ALLOWED_HOSTS
    );
    const sourceUrl = rawSourceUrl
      ? appendUnsplashUtm(rawSourceUrl, utmSource)
      : null;

    const rawProfileUrl = sanitizePublicHttpsUrl(
      photo.user?.links?.html,
      UNSPLASH_ALLOWED_HOSTS
    );
    const creatorUrl = rawProfileUrl
      ? appendUnsplashUtm(rawProfileUrl, utmSource)
      : null;

    const creator =
      cleanString(photo.user?.name) || cleanString(photo.user?.username);
    const attributionText = creator
      ? `Photo by ${creator} on Unsplash`
      : "Photo on Unsplash";

    const tags = Array.isArray(photo.tags)
      ? photo.tags
          .map((t) =>
            typeof t === "string" ? cleanString(t) : cleanString(t?.title)
          )
          .filter(Boolean)
      : [];

    const color =
      typeof photo.color === "string" && /^#[0-9a-fA-F]{6}$/.test(photo.color.trim())
        ? photo.color.trim()
        : null;

    items.push({
      id,
      provider: "unsplash",
      title:
        cleanString(photo.description) ||
        cleanString(photo.alt_description) ||
        null,
      imageUrl: bestRegularUrl || thumbnailUrl,
      thumbnailUrl,
      regularUrl: bestRegularUrl,
      downloadUrl,
      sourceUrl,
      creator,
      creatorUrl,
      width,
      height,
      dominantColorHex: color,
      tags: [...new Set(tags)],
      licenseName: "Unsplash License",
      licenseUrl: "https://unsplash.com/license",
      requiresAttribution: true,
      attributionText,
      attributionNotice: "Credit the photographer with profile attribution and link to Unsplash.",
      allowsCommercialUse: true,
      allowsStandaloneRedistribution: false,
      allowsPosterWorkspaceUse: false,
      requiresDownloadTracking: true,
      downloadTrackingEndpoint,
    });
  }

  const totalHits =
    typeof rawJson.total === "number" && rawJson.total >= 0
      ? Math.trunc(rawJson.total)
      : items.length;
  const totalPages =
    typeof rawJson.total_pages === "number" && rawJson.total_pages >= 0
      ? Math.trunc(rawJson.total_pages)
      : totalHits === 0
        ? 0
        : Math.ceil(totalHits / params.perPage);

  return {
    normalized: true,
    schemaVersion: SCHEMA_VERSION,
    provider: "unsplash",
    query: params.query,
    page: params.page,
    perPage: params.perPage,
    totalHits,
    totalPages,
    hasNextPage: items.length > 0 && params.page < totalPages,
    attributionNotice:
      "Hotlink Unsplash CDN URLs, display photographer & Unsplash attribution, and trigger download tracking on confirmed use.",
    items,
  };
}
