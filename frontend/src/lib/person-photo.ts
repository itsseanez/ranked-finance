/** What the API says about a person's photo: `GET /api/v1/me`, household people, account owners. */
export type PhotoInfo = {
  id?: string | null;
  hasPhoto?: boolean;
  photoVersion?: string | null;
};

/**
 * The URL of a person's profile photo, or null when they have none. The version changes with every
 * upload, so a new photo shows at once instead of waiting out the browser's cache.
 */
export function personPhotoUrl(person: PhotoInfo): string | null {
  if (!person.id || !person.hasPhoto) return null;
  const url = `/api/v1/people/${encodeURIComponent(person.id)}/photo`;
  return person.photoVersion
    ? `${url}?v=${encodeURIComponent(person.photoVersion)}`
    : url;
}
