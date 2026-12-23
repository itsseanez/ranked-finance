import { afterEach, describe, expect, it, vi } from "vitest";
import {
  NotAnImageError,
  PHOTO_SIZE,
  shrinkPhoto,
  squareCrop,
  UnreadablePhotoError,
} from "@/features/households/shrink-photo";

describe("squareCrop", () => {
  it("cropsALandscapePhotoToItsCenteredSquare", () => {
    expect(squareCrop(4000, 3000)).toEqual({ x: 500, y: 0, size: 3000 });
  });

  it("cropsAPortraitPhotoToItsCenteredSquare", () => {
    expect(squareCrop(3024, 4032)).toEqual({ x: 0, y: 504, size: 3024 });
  });

  it("keepsASquarePhotoWhole", () => {
    expect(squareCrop(800, 800)).toEqual({ x: 0, y: 0, size: 800 });
  });

  it("roundsAnOddDifferenceDown", () => {
    expect(squareCrop(301, 300)).toEqual({ x: 0, y: 0, size: 300 });
  });
});

/** Stands in for the browser's decoder and canvas, which jsdom doesn't have. */
function stubCanvas(webp = true) {
  const drawImage = vi.fn();
  const canvases: HTMLCanvasElement[] = [];
  vi.stubGlobal(
    "createImageBitmap",
    vi.fn(async () => ({ width: 4000, height: 3000, close: vi.fn() })),
  );
  vi.spyOn(HTMLCanvasElement.prototype, "getContext").mockImplementation(
    function (this: HTMLCanvasElement) {
      canvases.push(this);
      return { drawImage } as unknown as CanvasRenderingContext2D;
    } as unknown as HTMLCanvasElement["getContext"],
  );
  vi.spyOn(HTMLCanvasElement.prototype, "toBlob").mockImplementation(
    (callback: BlobCallback, type?: string) => {
      const sent = type === "image/webp" && !webp ? "image/png" : type;
      callback(new Blob([new Uint8Array(20_000)], { type: sent }));
    },
  );
  return { drawImage, canvases };
}

afterEach(() => {
  vi.unstubAllGlobals();
  vi.restoreAllMocks();
});

describe("shrinkPhoto", () => {
  it("drawsTheCenteredSquareOnto256By256AsWebp", async () => {
    const { drawImage, canvases } = stubCanvas();

    const blob = await shrinkPhoto(
      new File(["x"], "phone.jpg", { type: "image/jpeg" }),
    );

    expect(blob.type).toBe("image/webp");
    expect(blob.size).toBeLessThanOrEqual(512 * 1024);
    expect(canvases[0].width).toBe(PHOTO_SIZE);
    expect(canvases[0].height).toBe(PHOTO_SIZE);
    expect(drawImage).toHaveBeenCalledWith(
      expect.anything(),
      500,
      0,
      3000,
      3000,
      0,
      0,
      256,
      256,
    );
  });

  it("fallsBackToJpegWhenTheBrowserCantMakeWebp", async () => {
    stubCanvas(false);

    const blob = await shrinkPhoto(
      new File(["x"], "phone.png", { type: "image/png" }),
    );

    expect(blob.type).toBe("image/jpeg");
  });

  it("refusesAFileThatIsntAnImage", async () => {
    stubCanvas();

    await expect(
      shrinkPhoto(new File(["%PDF"], "doc.pdf", { type: "application/pdf" })),
    ).rejects.toBeInstanceOf(NotAnImageError);
  });

  it("refusesAnImageTheBrowserCantDecode", async () => {
    stubCanvas();
    vi.stubGlobal(
      "createImageBitmap",
      vi.fn(async () => {
        throw new DOMException("bad", "InvalidStateError");
      }),
    );

    await expect(
      shrinkPhoto(new File(["junk"], "fake.jpg", { type: "image/jpeg" })),
    ).rejects.toBeInstanceOf(UnreadablePhotoError);
  });

  it("turnsThePhotoUprightFromItsCameraData", async () => {
    stubCanvas();
    const file = new File(["x"], "phone.jpg", { type: "image/jpeg" });

    await shrinkPhoto(file);

    expect(createImageBitmap).toHaveBeenCalledWith(file, {
      imageOrientation: "from-image",
    });
  });
});
