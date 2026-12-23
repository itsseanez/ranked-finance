/** The side of the square photo the browser uploads, in pixels. */
export const PHOTO_SIZE = 256;

const QUALITY = 0.85;

/** The chosen file isn't an image this browser can open. */
export class NotAnImageError extends Error {
  constructor() {
    super("The chosen file isn't an image.");
    this.name = "NotAnImageError";
  }
}

/** The file says it's an image, but this browser can't open it (a HEIC photo in most browsers). */
export class UnreadablePhotoError extends Error {
  constructor() {
    super("The browser couldn't open the chosen image.");
    this.name = "UnreadablePhotoError";
  }
}

/** The largest centered square inside a width × height picture: where it starts and its side. */
export function squareCrop(
  width: number,
  height: number,
): { x: number; y: number; size: number } {
  const size = Math.min(width, height);
  return {
    x: Math.floor((width - size) / 2),
    y: Math.floor((height - size) / 2),
    size,
  };
}

type Decoded = {
  source: CanvasImageSource;
  width: number;
  height: number;
  close: () => void;
};

/** Opens the file as a picture (turned upright from its camera data where the browser does that). */
async function decode(file: File): Promise<Decoded> {
  if (typeof createImageBitmap === "function") {
    const bitmap = await createImageBitmap(file, {
      imageOrientation: "from-image",
    });
    return {
      source: bitmap,
      width: bitmap.width,
      height: bitmap.height,
      close: () => bitmap.close(),
    };
  }
  const url = URL.createObjectURL(file);
  const image = new Image();
  image.src = url;
  try {
    await image.decode();
  } catch (error) {
    URL.revokeObjectURL(url);
    throw error;
  }
  return {
    source: image,
    width: image.naturalWidth,
    height: image.naturalHeight,
    close: () => URL.revokeObjectURL(url),
  };
}

function toBlob(canvas: HTMLCanvasElement, type: string) {
  return new Promise<Blob | null>((resolve) =>
    canvas.toBlob(resolve, type, QUALITY),
  );
}

/**
 * Any normal photo, a phone's included, as a 256×256 WebP (JPEG where the browser can't make WebP):
 * its centered square, shrunk. A few tens of KB, well under the server's 512 KB. Throws
 * NotAnImageError for a file that isn't an image, UnreadablePhotoError for one that can't be opened.
 */
export async function shrinkPhoto(file: File): Promise<Blob> {
  if (!file.type.startsWith("image/")) throw new NotAnImageError();
  let picture: Decoded;
  try {
    picture = await decode(file);
  } catch {
    throw new UnreadablePhotoError();
  }
  try {
    if (picture.width === 0 || picture.height === 0)
      throw new UnreadablePhotoError();
    const canvas = document.createElement("canvas");
    canvas.width = PHOTO_SIZE;
    canvas.height = PHOTO_SIZE;
    const context = canvas.getContext("2d");
    if (!context) throw new Error("This browser can't draw images.");
    context.imageSmoothingQuality = "high";
    const { x, y, size } = squareCrop(picture.width, picture.height);
    context.drawImage(
      picture.source,
      x,
      y,
      size,
      size,
      0,
      0,
      PHOTO_SIZE,
      PHOTO_SIZE,
    );
    // A browser that can't make WebP quietly makes a PNG instead; JPEG is smaller.
    const webp = await toBlob(canvas, "image/webp");
    if (webp?.type === "image/webp") return webp;
    const jpeg = await toBlob(canvas, "image/jpeg");
    if (!jpeg) throw new Error("This browser couldn't save the photo.");
    return jpeg;
  } finally {
    picture.close();
  }
}
