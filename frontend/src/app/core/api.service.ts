import { HttpClient, HttpHeaders, HttpParams, HttpResponse } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { Account, CreateAccountRequest, EntryType, Page, Transaction, Transfer, TransferRequest } from './models';

export interface TransactionQuery {
  page: number;
  size: number;
  from?: string | null; // yyyy-MM-dd, inclusive (UTC)
  to?: string | null; // yyyy-MM-dd, inclusive (UTC)
  type?: EntryType | null;
}

/** Thin typed wrapper around the REST API. All calls go through /api (proxied to the backend). */
@Injectable({ providedIn: 'root' })
export class ApiService {
  private readonly http = inject(HttpClient);
  private readonly base = '/api';

  getAccounts(): Observable<Account[]> {
    return this.http.get<Account[]>(`${this.base}/accounts`);
  }

  /** Extra feature: open a new account (201 Created). */
  createAccount(request: CreateAccountRequest): Observable<Account> {
    return this.http.post<Account>(`${this.base}/accounts`, request);
  }

  getAccount(id: number): Observable<Account> {
    return this.http.get<Account>(`${this.base}/accounts/${id}`);
  }

  getTransactions(accountId: number, query: TransactionQuery): Observable<Page<Transaction>> {
    let params = new HttpParams().set('page', query.page).set('size', query.size);
    if (query.from) params = params.set('from', query.from);
    if (query.to) params = params.set('to', query.to);
    if (query.type) params = params.set('type', query.type);
    return this.http.get<Page<Transaction>>(`${this.base}/accounts/${accountId}/transactions`, { params });
  }

  /**
   * The idempotency key makes a retry of the same submission safe: the server will not move the
   * money twice. Response status is 201 for a new transfer, 200 for a replay.
   */
  createTransfer(request: TransferRequest, idempotencyKey: string): Observable<HttpResponse<Transfer>> {
    const headers = new HttpHeaders({ 'Idempotency-Key': idempotencyKey });
    return this.http.post<Transfer>(`${this.base}/transfers`, request, { headers, observe: 'response' });
  }
}
