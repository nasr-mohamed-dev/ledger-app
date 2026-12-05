import { Component, Input, OnInit, inject, signal } from '@angular/core';
import { DatePipe, DecimalPipe } from '@angular/common';
import { AbstractControl, FormControl, FormGroup, ReactiveFormsModule, ValidationErrors } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { ApiService } from '../core/api.service';
import { toDisplayError } from '../core/errors';
import { Account, EntryType, Page, Transaction, ViewState } from '../core/models';

@Component({
  selector: 'app-transactions',
  standalone: true,
  imports: [ReactiveFormsModule, RouterLink, DecimalPipe, DatePipe],
  template: `
    <a routerLink="/accounts" class="back">← Accounts</a>
    <div class="page-head">
      <div>
        <h1>Transaction history</h1>
        @if (account(); as a) {
          <p class="muted">
            <span class="mono">{{ a.accountNumber }}</span> · {{ a.ownerName }} · Balance
            <strong>{{ a.balance | number: '1.2-2' }} {{ a.currency }}</strong>
          </p>
        }
      </div>
      <a class="button secondary" [routerLink]="['/transfer']" [queryParams]="{ from: accountId }">New transfer</a>
    </div>

    <form class="card filters" [formGroup]="filters" (ngSubmit)="applyFilters()" novalidate>
      <label>From <input type="date" formControlName="from" /></label>
      <label>To <input type="date" formControlName="to" /></label>
      <label>
        Type
        <select formControlName="type">
          <option [ngValue]="null">All</option>
          <option [ngValue]="'CREDIT'">Credit (money in)</option>
          <option [ngValue]="'DEBIT'">Debit (money out)</option>
        </select>
      </label>
      <div class="filter-actions">
        <button type="submit">Apply</button>
        <button type="button" class="secondary" (click)="clearFilters()">Clear</button>
      </div>
      @if (filters.hasError('dateRange')) {
        <span class="field-error full">"From" date must be on or before "To" date.</span>
      }
      <span class="hint full">Dates are calendar days in UTC; both ends are included.</span>
    </form>

    @switch (state()) {
      @case ('loading') {
        <div class="state" role="status"><span class="spinner"></span> Loading transactions…</div>
      }
      @case ('error') {
        <div class="state error" role="alert">
          <p>Couldn't load transactions. {{ error() }}</p>
          <button type="button" (click)="load()">Try again</button>
        </div>
      }
      @case ('ready') {
        @if (page(); as p) {
          @if (p.content.length === 0) {
            <div class="state empty">
              @if (hasActiveFilters()) {
                <p>No transactions match these filters.</p>
                <button type="button" class="secondary" (click)="clearFilters()">Clear filters</button>
              } @else {
                <p>This account has no transactions yet.</p>
              }
            </div>
          } @else {
            <div class="card table-wrap">
              <table>
                <thead>
                  <tr>
                    <th>Date (UTC)</th>
                    <th>Type</th>
                    <th>Description</th>
                    <th class="num">Amount</th>
                    <th class="num">Balance after</th>
                  </tr>
                </thead>
                <tbody>
                  @for (t of p.content; track t.id) {
                    <tr>
                      <td class="mono">{{ t.createdAt | date: 'yyyy-MM-dd HH:mm' : 'UTC' }}</td>
                      <td><span class="pill" [class.credit]="t.type === 'CREDIT'" [class.debit]="t.type === 'DEBIT'">{{ t.type }}</span></td>
                      <td>{{ t.description ?? '—' }}</td>
                      <td class="num" [class.credit-text]="t.type === 'CREDIT'" [class.debit-text]="t.type === 'DEBIT'">
                        {{ t.type === 'DEBIT' ? '−' : '+' }}{{ t.amount | number: '1.2-2' }}
                      </td>
                      <td class="num">{{ t.balanceAfter | number: '1.2-2' }}</td>
                    </tr>
                  }
                </tbody>
              </table>
            </div>

            <div class="pager">
              <button type="button" class="secondary" (click)="goTo(p.page - 1)" [disabled]="p.page === 0">‹ Previous</button>
              <span>Page {{ p.page + 1 }} of {{ p.totalPages }} · {{ p.totalElements }} transactions</span>
              <button type="button" class="secondary" (click)="goTo(p.page + 1)" [disabled]="p.page + 1 >= p.totalPages">Next ›</button>
              <label class="page-size">
                Per page
                <select [value]="pageSize" (change)="changePageSize($event)">
                  @for (s of pageSizes; track s) {
                    <option [value]="s" [selected]="s === pageSize">{{ s }}</option>
                  }
                </select>
              </label>
            </div>
          }
        }
      }
    }
  `,
})
export class TransactionsComponent implements OnInit {
  private readonly api = inject(ApiService);

  /** Bound from the :id route parameter. */
  @Input() id!: string;

  readonly pageSizes = [5, 10, 20, 50];
  pageSize = 10;
  private pageIndex = 0;

  readonly state = signal<ViewState>('loading');
  readonly error = signal('');
  readonly page = signal<Page<Transaction> | null>(null);
  readonly account = signal<Account | null>(null);

  readonly filters = new FormGroup(
    {
      from: new FormControl<string | null>(null),
      to: new FormControl<string | null>(null),
      type: new FormControl<EntryType | null>(null),
    },
    { validators: (g: AbstractControl): ValidationErrors | null => {
        const from = g.get('from')?.value;
        const to = g.get('to')?.value;
        return from && to && from > to ? { dateRange: true } : null; // yyyy-MM-dd compares lexically
      } },
  );

  /** Filters actually used for the current results (only updated on Apply). */
  private applied = this.filters.getRawValue();

  get accountId(): number {
    return Number(this.id);
  }

  ngOnInit(): void {
    this.api.getAccount(this.accountId).subscribe({
      next: (a) => this.account.set(a),
      error: () => this.account.set(null), // the history request below reports the error
    });
    this.load();
  }

  load(): void {
    this.state.set('loading');
    this.api
      .getTransactions(this.accountId, {
        page: this.pageIndex,
        size: this.pageSize,
        from: this.applied.from,
        to: this.applied.to,
        type: this.applied.type,
      })
      .subscribe({
        next: (page) => {
          // If filters shrank the result set, step back to the last page that exists.
          if (page.content.length === 0 && page.page > 0 && page.totalPages > 0) {
            this.pageIndex = page.totalPages - 1;
            this.load();
            return;
          }
          this.page.set(page);
          this.state.set('ready');
        },
        error: (err) => {
          this.error.set(toDisplayError(err).message);
          this.state.set('error');
        },
      });
  }

  applyFilters(): void {
    if (this.filters.invalid) return;
    this.applied = this.filters.getRawValue();
    this.pageIndex = 0;
    this.load();
  }

  clearFilters(): void {
    this.filters.reset({ from: null, to: null, type: null });
    this.applyFilters();
  }

  hasActiveFilters(): boolean {
    return !!(this.applied.from || this.applied.to || this.applied.type);
  }

  goTo(pageIndex: number): void {
    this.pageIndex = Math.max(0, pageIndex);
    this.load();
  }

  changePageSize(event: Event): void {
    this.pageSize = Number((event.target as HTMLSelectElement).value);
    this.pageIndex = 0;
    this.load();
  }
}
