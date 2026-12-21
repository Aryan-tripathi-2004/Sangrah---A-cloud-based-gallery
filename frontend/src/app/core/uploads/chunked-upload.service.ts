import { Injectable, inject, signal, PLATFORM_ID } from '@angular/core';
import { isPlatformBrowser } from '@angular/common';
import { HttpClient, HttpEventType, HttpRequest } from '@angular/common/http';
import { firstValueFrom } from 'rxjs';
import { API_BASE_URL } from '../config/api.tokens';
import { ChunkUploadSessionResponse } from '../api/models/api.models';
import { extractErrorMessage } from '../errors/api-error.model';

export const MAX_UPLOAD_FILE_BYTES = 10 * 1024 * 1024 * 1024; // 10 GB

export const ACCEPTED_MEDIA_MIME_PREFIXES = ['image/', 'video/'];
export const ACCEPTED_MEDIA_EXTENSIONS = new Set([
  'jpg', 'jpeg', 'png', 'gif', 'webp', 'bmp', 'tiff', 'tif', 'heic', 'heif',
  'avif', 'svg', 'raw', 'cr2', 'nef', 'arw', 'dng',
  'mp4', 'mov', 'mkv', 'webm', 'avi', 'wmv', 'flv', 'm4v', '3gp', 'mpeg', 'mpg',
]);

export type UploadTarget =
  | { kind: 'gallery' }
  | { kind: 'event'; eventId: string };

export interface QueuedUploadItem {
  id: string;
  file: File;
  status: 'waiting' | 'uploading' | 'completed' | 'failed' | 'cancelled';
  progressPercent: number;
  errorMessage?: string;
  sessionId?: string;
  uploadedMediaId?: string;
  type: 'IMAGE' | 'VIDEO';
}

@Injectable({ providedIn: 'root' })
export class ChunkedUploadService {
  private readonly http = inject(HttpClient);
  private readonly baseUrl = `${inject(API_BASE_URL)}/api/v1`;
  private readonly platformId = inject(PLATFORM_ID);

  validateFile(file: File): string | null {
    if (!file) {
      return 'Missing file reference.';
    }
    if (file.size <= 0) {
      return 'File is empty.';
    }
    if (file.size > MAX_UPLOAD_FILE_BYTES) {
      return 'File size exceeds 10 GB limit.';
    }
    const mime = (file.type || '').toLowerCase();
    const ext = file.name.includes('.') ? file.name.split('.').pop()?.toLowerCase() || '' : '';
    const mimeSupported = ACCEPTED_MEDIA_MIME_PREFIXES.some((prefix) => mime.startsWith(prefix));
    const extSupported = ACCEPTED_MEDIA_EXTENSIONS.has(ext);
    if (!mimeSupported && !extSupported) {
      return 'Unsupported file format.';
    }
    return null;
  }

  detectMediaCategory(file: File): 'IMAGE' | 'VIDEO' {
    const mime = (file.type || '').toLowerCase();
    if (mime.startsWith('video/')) return 'VIDEO';
    const ext = file.name.includes('.') ? file.name.split('.').pop()?.toLowerCase() || '' : '';
    if (['mp4', 'mov', 'mkv', 'webm', 'avi', 'wmv', 'flv', 'm4v', '3gp', 'mpeg', 'mpg'].includes(ext)) {
      return 'VIDEO';
    }
    return 'IMAGE';
  }

  async uploadSingleFile(
    target: UploadTarget,
    file: File,
    onProgress: (percent: number) => void,
    abortSignal?: AbortSignal
  ): Promise<{ sessionId: string; result: unknown }> {
    const validationError = this.validateFile(file);
    if (validationError) {
      throw new Error(validationError);
    }
    if (!isPlatformBrowser(this.platformId)) {
      throw new Error('File upload is only supported in the browser.');
    }

    const initUrl = target.kind === 'gallery'
      ? `${this.baseUrl}/gallery/uploads/init`
      : `${this.baseUrl}/events/${target.eventId}/media/uploads/init`;

    const initPayload = {
      originalFileName: file.name,
      declaredMimeType: file.type || 'application/octet-stream',
      declaredSizeBytes: file.size,
    };

    const session = await firstValueFrom(
      this.http.post<ChunkUploadSessionResponse>(initUrl, initPayload)
    );

    const chunkSize = Math.max(1024 * 1024, session.chunkSizeBytes || 5 * 1024 * 1024);
    const totalChunks = session.totalChunks || Math.max(1, Math.ceil(file.size / chunkSize));
    const completedSet = new Set<number>(session.uploadedChunks || []);
    const chunkProgress = new Array<number>(totalChunks).fill(0);

    for (const idx of completedSet) {
      if (idx >= 0 && idx < totalChunks) {
        chunkProgress[idx] = 1;
      }
    }

    const emitOverallProgress = () => {
      const sum = chunkProgress.reduce((acc, v) => acc + v, 0);
      const pct = Math.min(99, Math.round((sum / totalChunks) * 95));
      onProgress(pct);
    };

    emitOverallProgress();

    const pendingIndices: number[] = [];
    for (let i = 0; i < totalChunks; i++) {
      if (!completedSet.has(i)) {
        pendingIndices.push(i);
      }
    }

    try {
      const concurrency = 3;
      let cursor = 0;

      const worker = async () => {
        while (cursor < pendingIndices.length) {
          if (abortSignal?.aborted) {
            throw new Error('Upload cancelled.');
          }
          const idx = pendingIndices[cursor++];
          const start = idx * chunkSize;
          const end = Math.min(file.size, start + chunkSize);
          const slice = file.slice(start, end);
          await this.uploadChunkWithRetry(session.sessionId, idx, slice, (ratio) => {
            chunkProgress[idx] = ratio;
            emitOverallProgress();
          }, abortSignal);
          chunkProgress[idx] = 1;
          emitOverallProgress();
        }
      };

      const workers = Array.from({ length: Math.min(concurrency, Math.max(1, pendingIndices.length)) }, () => worker());
      await Promise.all(workers);

      if (abortSignal?.aborted) {
        throw new Error('Upload cancelled.');
      }

      onProgress(97);
      const completeUrl = target.kind === 'gallery'
        ? `${this.baseUrl}/gallery/uploads/${session.sessionId}/complete`
        : `${this.baseUrl}/events/${target.eventId}/media/uploads/${session.sessionId}/complete`;

      const result = await firstValueFrom(this.http.post(completeUrl, {}));
      onProgress(100);
      return { sessionId: session.sessionId, result };
    } catch (err) {
      if (abortSignal?.aborted) {
        firstValueFrom(this.http.delete(`${this.baseUrl}/media/uploads/${session.sessionId}`)).catch(() => undefined);
      }
      throw new Error(extractErrorMessage(err, err instanceof Error ? err.message : 'Upload failed.'));
    }
  }

  private async uploadChunkWithRetry(
    sessionId: string,
    chunkIndex: number,
    chunkBlob: Blob,
    onChunkProgress: (ratio: number) => void,
    abortSignal?: AbortSignal
  ): Promise<void> {
    let lastErr: unknown;
    for (let attempt = 1; attempt <= 3; attempt++) {
      if (abortSignal?.aborted) {
        throw new Error('Upload cancelled.');
      }
      try {
        const formData = new FormData();
        formData.append('file', chunkBlob, `chunk_${chunkIndex}.part`);
        const req = new HttpRequest(
          'PUT',
          `${this.baseUrl}/media/uploads/${sessionId}/chunks/${chunkIndex}`,
          formData,
          { reportProgress: true }
        );

        await new Promise<void>((resolve, reject) => {
          const sub = this.http.request(req).subscribe({
            next: (ev) => {
              if (ev.type === HttpEventType.UploadProgress && ev.total) {
                onChunkProgress(Math.min(1, ev.loaded / ev.total));
              } else if (ev.type === HttpEventType.Response) {
                onChunkProgress(1);
                resolve();
              }
            },
            error: (err) => reject(err),
          });
          if (abortSignal) {
            const onAbort = () => {
              sub.unsubscribe();
              reject(new Error('Upload cancelled.'));
            };
            abortSignal.addEventListener('abort', onAbort, { once: true });
          }
        });
        return;
      } catch (err) {
        lastErr = err;
        if (abortSignal?.aborted) {
          throw err;
        }
        if (attempt < 3) {
          await new Promise((r) => setTimeout(r, 400 * attempt));
        }
      }
    }
    throw lastErr;
  }
}
