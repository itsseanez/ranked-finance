/** The flat color pictures in assets/pictures: Microsoft's Fluent Emoji (MIT, see its LICENSE). */
const files = import.meta.glob<string>("@/assets/pictures/*.svg", {
  eager: true,
  query: "?url",
  import: "default",
});
const byName = new Map(
  Object.entries(files).map(([path, url]) => [
    path.slice(path.lastIndexOf("/") + 1, -".svg".length),
    url,
  ]),
);

/** A picture's address by its file name; a name with no file fails at startup, so tests catch it. */
export function picture(name: string): string {
  const url = byName.get(name);
  if (!url) throw new Error(`No picture named ${name}`);
  return url;
}
