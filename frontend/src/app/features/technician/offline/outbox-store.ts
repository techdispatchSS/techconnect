import { Injectable, InjectionToken } from '@angular/core';

import { JobStatus, PhotoPhase } from '../../controller/controller.models';
import { Coordinates, JobReport } from '../technician.models';

/** A step, photo or report saved on the phone to send when there is signal (#88). */
export type OutboxItem = StatusItem | PhotoItem | ReportItem;

interface BaseItem {
  /** Sent as the Idempotency-Key, so a retry after a dropped answer is done only once. */
  readonly key: string;
  readonly jobId: string;
  /** When the technician did it, on the phone's clock. */
  readonly createdAt: string;
}

export interface StatusItem extends BaseItem {
  readonly kind: 'status';
  readonly status: JobStatus;
  readonly reason: string | null;
  readonly at: Coordinates | null;
}

export interface PhotoItem extends BaseItem {
  readonly kind: 'photo';
  readonly phase: PhotoPhase;
  readonly photo: Blob;
}

export interface ReportItem extends BaseItem {
  readonly kind: 'report';
  readonly report: JobReport;
}

/** Where saved items live. Oldest first: they must reach the server in the order they happened. */
export interface OutboxStore {
  all(): Promise<OutboxItem[]>;
  add(item: OutboxItem): Promise<void>;
  remove(key: string): Promise<void>;
  clear(): Promise<void>;
}

export const OUTBOX_STORE = new InjectionToken<OutboxStore>('OutboxStore', {
  providedIn: 'root',
  factory: () =>
    typeof indexedDB === 'undefined' ? new MemoryOutboxStore() : new IndexedDbOutboxStore(),
});

/** Kept in IndexedDB, which holds photos as they are and survives the app being closed. */
@Injectable()
export class IndexedDbOutboxStore implements OutboxStore {
  private static readonly DB = 'techconnect-technician';
  private static readonly STORE = 'outbox';
  private db: Promise<IDBDatabase> | null = null;

  async all(): Promise<OutboxItem[]> {
    const rows = await this.run<{ seq: number; item: OutboxItem }[]>('readonly', (store) =>
      store.getAll(),
    );
    return rows.sort((a, b) => a.seq - b.seq).map((row) => row.item);
  }

  async add(item: OutboxItem): Promise<void> {
    await this.run('readwrite', (store) => store.add({ item, key: item.key }));
  }

  async remove(key: string): Promise<void> {
    const rows = await this.run<{ seq: number; key: string }[]>('readonly', (store) =>
      store.getAll(),
    );
    const row = rows.find((r) => r.key === key);
    if (row) {
      await this.run('readwrite', (store) => store.delete(row.seq));
    }
  }

  async clear(): Promise<void> {
    await this.run('readwrite', (store) => store.clear());
  }

  private open(): Promise<IDBDatabase> {
    this.db ??= new Promise((resolve, reject) => {
      const request = indexedDB.open(IndexedDbOutboxStore.DB, 1);
      request.onupgradeneeded = () =>
        request.result.createObjectStore(IndexedDbOutboxStore.STORE, {
          keyPath: 'seq',
          autoIncrement: true,
        });
      request.onsuccess = () => resolve(request.result);
      request.onerror = () => reject(request.error);
    });
    return this.db;
  }

  private async run<T>(
    mode: IDBTransactionMode,
    action: (store: IDBObjectStore) => IDBRequest,
  ): Promise<T> {
    const db = await this.open();
    return new Promise<T>((resolve, reject) => {
      const request = action(
        db.transaction(IndexedDbOutboxStore.STORE, mode).objectStore(IndexedDbOutboxStore.STORE),
      );
      request.onsuccess = () => resolve(request.result as T);
      request.onerror = () => reject(request.error);
    });
  }
}

/** In memory only: where there is no IndexedDB (tests, very old browsers). Lost on reload. */
export class MemoryOutboxStore implements OutboxStore {
  private items: OutboxItem[] = [];

  all(): Promise<OutboxItem[]> {
    return Promise.resolve([...this.items]);
  }

  add(item: OutboxItem): Promise<void> {
    this.items.push(item);
    return Promise.resolve();
  }

  remove(key: string): Promise<void> {
    this.items = this.items.filter((item) => item.key !== key);
    return Promise.resolve();
  }

  clear(): Promise<void> {
    this.items = [];
    return Promise.resolve();
  }
}
