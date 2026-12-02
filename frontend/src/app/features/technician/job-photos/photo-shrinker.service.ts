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
      const bitmap = await createImageBitmap(file, { imageOrientation: 'from-image' });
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
}
