import { HttpErrorResponse } from '@angular/common/http';
import { ApiProblem } from './models';

export interface DisplayError {
  message: string;
  code?: string;
  fieldErrors: Record<string, string>;
}

/** Turns any failed HTTP call into a message an operator can act on. */
export function toDisplayError(err: unknown): DisplayError {
  if (err instanceof HttpErrorResponse) {
    if (err.status === 0) {
      return {
        message: 'Cannot reach the server. Check your connection or that the backend is running, then try again.',
        fieldErrors: {},
      };
    }
    const problem = isProblem(err.error) ? err.error : undefined;
    if (problem?.detail) {
      return { message: problem.detail, code: problem.code, fieldErrors: problem.errors ?? {} };
    }
    if (err.status >= 500) {
      return { message: 'The server ran into a problem. Please try again in a moment.', fieldErrors: {} };
    }
    return { message: `Request failed (${err.status} ${err.statusText}).`, fieldErrors: {} };
  }
  return { message: 'Something unexpected went wrong.', fieldErrors: {} };
}

function isProblem(body: unknown): body is ApiProblem {
  return typeof body === 'object' && body !== null && ('detail' in body || 'code' in body);
}

/** crypto.randomUUID needs a secure context (https or localhost); fall back otherwise. */
export function newIdempotencyKey(): string {
  if (typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function') {
    return crypto.randomUUID();
  }
  return `${Date.now().toString(36)}-${Math.random().toString(36).slice(2)}-${Math.random().toString(36).slice(2)}`;
}
