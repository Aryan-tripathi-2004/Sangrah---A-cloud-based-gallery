import { Injectable, inject, PLATFORM_ID } from '@angular/core';
import { isPlatformBrowser } from '@angular/common';
import { HttpClient } from '@angular/common/http';
import { Observable, from, of, timer } from 'rxjs';
import { concatMap, map, switchMap, tap, toArray } from 'rxjs/operators';

export interface MediaDownloadTarget {
  readonly url: string;
  readonly fileName: string;
}

/**
 * Shared client-side download helper fetching authenticated binary responses as Blobs
 * so cross-origin media saves directly to disk without exposing auth tokens in URLs.
 */
@Injectable({ providedIn: 'root' })
export class MediaDownloadService {
  private readonly http = inject(HttpClient);
  private readonly isBrowser = isPlatformBrowser(inject(PLATFORM_ID));

  saveBlobToDisk(blob: Blob, fileName: string): void {
    if (!this.isBrowser) {
      return;
    }
    const objectUrl = URL.createObjectURL(blob);
    const link = document.createElement('a');
    link.href = objectUrl;
    link.download = (fileName || 'media').trim() || 'media';
    link.style.display = 'none';
    document.body.appendChild(link);
    link.click();
    document.body.removeChild(link);
    setTimeout(() => URL.revokeObjectURL(objectUrl), 1500);
  }

  downloadFile(url: string, fileName: string): Observable<void> {
    if (!this.isBrowser || !url) {
      return of(void 0);
    }
    return this.http.get(url, { responseType: 'blob' }).pipe(
      tap((blob) => this.saveBlobToDisk(blob, fileName)),
      map(() => void 0)
    );
  }

  downloadMultipleFiles(items: ReadonlyArray<MediaDownloadTarget>, delayMs = 200): Observable<void> {
    if (!this.isBrowser || items.length === 0) {
      return of(void 0);
    }
    return from(items).pipe(
      concatMap((item, index) => {
        const trigger$ = this.downloadFile(item.url, item.fileName);
        return index === 0 || delayMs <= 0
          ? trigger$
          : timer(delayMs).pipe(switchMap(() => trigger$));
      }),
      toArray(),
      map(() => void 0)
    );
  }
}
