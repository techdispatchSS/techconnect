import { Injectable } from '@angular/core';

/** Longest edge kept: plenty to see a fault or a finished install, a fraction of the upload. */
const MAX_EDGE = 1600;
const QUALITY = 0.85;

/**
 * Makes a phone camera photo small enough to send over mobile data: scaled down to
 * {@link MAX_EDGE} pixels on its longest side and re-encoded as JPEG. Re-encoding also drops
 * the photo's metadata (including its GPS position). If the browser can't do it, the original
 * file goes as it is and the server's own checks still apply.
 */
@Injectable({ providedIn: 'root' })
export class PhotoShrinker {
  async shrink(file: File): Promise<Blob> {
    if (typeof createImageBitmap !== 'function' || typeof document === 'undefined') {
      return file;
    }
    try {
      const bitmap = await this.decode(file);
      const scale = Math.min(1, MAX_EDGE / Math.max(bitmap.width, bitmap.height));
      const canvas = document.createElement('canvas');
      canvas.width = Math.round(bitmap.width * scale);
      canvas.height = Math.round(bitmap.height * scale);
      const context = canvas.getContext('2d');
      if (!context) {
        return file;
      }
      context.drawImage(bitmap, 0, 0, canvas.width, canvas.height);
      bitmap.close();
      const blob = await new Promise<Blob | null>((resolve) =>
        canvas.toBlob(resolve, 'image/jpeg', QUALITY),
      );
      return blob ?? file;
    } catch {
      return file;
    }
  }

  /**
   * Decodes the photo already scaled down to {@link MAX_EDGE} wide where the browser can, so a
   * full-size camera photo (around 50 MB once decoded) is never held in memory on a small phone.
   * The canvas step then caps the longest edge.
   */
  private async decode(file: File): Promise<ImageBitmap> {
    // A small file is a small picture: decoding it at 1600 wide would only enlarge it.
    if (file.size < 1_500_000) {
      return createImageBitmap(file, { imageOrientation: 'from-image' });
    }
    try {
      return await createImageBitmap(file, {
        imageOrientation: 'from-image',
        resizeWidth: MAX_EDGE,
        resizeQuality: 'high',
      });
    } catch {
      return createImageBitmap(file, { imageOrientation: 'from-image' });
    }
  }
}
