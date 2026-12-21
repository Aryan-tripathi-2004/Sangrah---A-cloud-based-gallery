import { HttpErrorResponse } from '@angular/common/http';

export interface FieldViolation {
  field?: string;
  message?: string;
}

export interface ProblemDetails {
  type?: string;
  title?: string;
  status?: number;
  detail?: string;
  message?: string;
  error?: string;
  instance?: string;
  timestamp?: string;
  errorCode?: string;
  resumesAt?: string;
  errors?: Record<string, string> | string[];
  violations?: Array<FieldViolation | string>;
}

export interface NormalizedErrorPayload {
  error: string;
  message: string;
  detail: string;
  title: string;
  status: number;
  errorCode?: string;
  resumesAt?: string;
}

/**
 * Normalized application-level API error conforming to RFC-9457 Problem Details.
 */
export class NormalizedApiError extends Error {
  public readonly status: number;
  public readonly title: string;
  public readonly detail: string;
  public readonly type?: string;
  public readonly instance?: string;
  public readonly errorCode?: string;
  public readonly resumesAt?: string;
  public readonly validationErrors?: Record<string, string>;
  public readonly raw?: HttpErrorResponse;

  public get error(): NormalizedErrorPayload {
    return {
      error: this.message,
      message: this.message,
      detail: this.detail,
      title: this.title,
      status: this.status,
      errorCode: this.errorCode,
      resumesAt: this.resumesAt,
    };
  }

  constructor(httpError: unknown) {
    let status = 500;
    let title = 'Application Error';
    let detail = 'An unexpected error occurred. Please try again.';
    let type: string | undefined;
    let instance: string | undefined;
    let errorCode: string | undefined;
    let resumesAt: string | undefined;
    let validationErrors: Record<string, string> | undefined;

    if (httpError instanceof HttpErrorResponse) {
      status = httpError.status || 500;
      title = httpError.statusText || 'Error';
      const rawBody: unknown = httpError.error;

      if (status >= 500) {
        detail = 'An unexpected system error occurred. Please try again later.';
        title = 'System Error';
      } else if (typeof rawBody === 'string') {
        detail = rawBody;
      } else if (isProblemDetailsObject(rawBody)) {
        detail = rawBody.detail || rawBody.message || rawBody.error || detail;
        title = rawBody.title || title;
        type = rawBody.type;
        instance = rawBody.instance;
        errorCode = rawBody.errorCode;
        resumesAt = rawBody.resumesAt;
        if (rawBody.errors && typeof rawBody.errors === 'object' && !Array.isArray(rawBody.errors)) {
          validationErrors = rawBody.errors;
        } else if (Array.isArray(rawBody.violations)) {
          validationErrors = parseViolations(rawBody.violations);
        }
      } else if (httpError.message) {
        detail = httpError.message;
      }
    } else if (httpError instanceof Error) {
      detail = httpError.message;
    } else if (typeof httpError === 'string') {
      detail = httpError;
    }

    super(detail);
    this.name = 'NormalizedApiError';
    this.status = status;
    this.title = title;
    this.detail = detail;
    this.type = type;
    this.instance = instance;
    this.errorCode = errorCode;
    this.resumesAt = resumesAt;
    this.validationErrors = validationErrors;
    if (httpError instanceof HttpErrorResponse) {
      this.raw = httpError;
    }

    Object.setPrototypeOf(this, NormalizedApiError.prototype);
  }
}

function isProblemDetailsObject(value: unknown): value is ProblemDetails {
  return typeof value === 'object' && value !== null;
}

function parseViolations(violations: Array<FieldViolation | string>): Record<string, string> {
  const result: Record<string, string> = {};
  for (const v of violations) {
    if (typeof v === 'object' && v !== null && v.field && v.message) {
      result[v.field] = v.message;
    } else if (typeof v === 'string') {
      const colonIdx = v.indexOf(':');
      if (colonIdx > 0) {
        result[v.substring(0, colonIdx).trim()] = v.substring(colonIdx + 1).trim();
      } else {
        result[v.trim()] = v.trim();
      }
    }
  }
  return result;
}

export function extractErrorMessage(error: unknown, fallbackMessage = 'An unexpected error occurred'): string {
  if (error instanceof NormalizedApiError) {
    return error.detail || error.message || fallbackMessage;
  }
  if (error instanceof HttpErrorResponse) {
    if (typeof error.error === 'string' && error.error.trim()) {
      return error.error;
    }
    if (isProblemDetailsObject(error.error)) {
      return error.error.detail || error.error.message || error.error.error || error.message || fallbackMessage;
    }
    return error.message || fallbackMessage;
  }
  if (error instanceof Error) {
    return error.message;
  }
  if (typeof error === 'string' && error.trim()) {
    return error;
  }
  return fallbackMessage;
}
