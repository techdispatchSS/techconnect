import { Injectable } from '@angular/core';

const PREFIX = 'tc.technician.offline.';

/**
 * The last answers the technician app had from the server, kept on the phone so the job list and
 * an open job can still be read without signal (#88). Best effort: storage that is full, blocked
 * or missing just means nothing is kept. Cleared on sign-out, as phones are shared.
 */
@Injectable({ providedIn: 'root' })
export class OfflineCache {
  get<T>(key: string): T | null {
    try {
      const raw = localStorage.getItem(PREFIX + key);
      return raw === null ? null : (JSON.parse(raw) as T);
    } catch {
      return null;
    }
  }

  set(key: string, value: unknown): void {
    try {
      localStorage.setItem(PREFIX + key, JSON.stringify(value));
    } catch {
      // Full or blocked: the copy is a convenience, so carry on without it.
    }
  }

  clear(): void {
    try {
      for (let i = localStorage.length - 1; i >= 0; i--) {
        const key = localStorage.key(i);
        if (key?.startsWith(PREFIX)) {
          localStorage.removeItem(key);
        }
      }
    } catch {
      // Nothing to clear.
    }
  }
}
