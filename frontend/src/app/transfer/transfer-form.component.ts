import { Component, DestroyRef, Input, OnInit, computed, inject, signal } from '@angular/core';
import { DecimalPipe } from '@angular/common';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import {
  AbstractControl,
  FormControl,
  FormGroup,
  ReactiveFormsModule,
  ValidationErrors,
  ValidatorFn,
  Validators,
} from '@angular/forms';
import { RouterLink } from '@angular/router';
import { ApiService } from '../core/api.service';
import { DisplayError, newIdempotencyKey, toDisplayError } from '../core/errors';
import { Account, Transfer, ViewState } from '../core/models';

/** At most two decimal places, e.g. 10, 10.5, 10.55. */
const moneyFormat: ValidatorFn = (control: AbstractControl): ValidationErrors | null => {
  const value = control.value;
  if (value === null || value === undefined || value === '') return null;
  return /^\d+(\.\d{1,2})?$/.test(String(value)) ? null : { moneyFormat: true };
};

@Component({
  selector: 'app-transfer-form',
  standalone: true,
  imports: [ReactiveFormsModule, DecimalPipe, RouterLink],
  template: `
    <div class="page-head">
      <h1>New transfer</h1>
    </div>

    @switch (state()) {
      @case ('loading') {
        <div class="state" role="status"><span class="spinner"></span> Loading accounts…</div>
      }
      @case ('error') {
        <div class="state error" role="alert">
          <p>Couldn't load accounts. {{ loadError() }}</p>
          <button type="button" (click)="loadAccounts()">Try again</button>
        </div>
      }
      @case ('ready') {
        @if (accounts().length < 2) {
          <div class="state empty">
            <p>You need at least two accounts to make a transfer.</p>
            <a routerLink="/accounts">Back to accounts</a>
          </div>
        } @else {
          @if (success(); as done) {
            <div class="banner success" role="status">
              Transferred <strong>{{ done.amount | number: '1.2-2' }}</strong>
              from {{ labelOf(done.sourceAccountId) }} to {{ labelOf(done.destinationAccountId) }}.
              <span class="muted mono">Ref {{ done.id }}</span>
            </div>
          }

          @if (serverError(); as err) {
            <div class="banner error" role="alert">
              <strong>Transfer rejected.</strong> {{ err.message }}
            </div>
          }

          <form class="card form" [formGroup]="form" (ngSubmit)="submit()" novalidate>
            <label>
              From account
              <select formControlName="sourceAccountId" [class.invalid]="showError('sourceAccountId')">
                <option [ngValue]="null" disabled>Select source account</option>
                @for (a of accounts(); track a.id) {
                  <option [ngValue]="a.id">
                    {{ a.accountNumber }} · {{ a.ownerName }} ({{ a.balance | number: '1.2-2' }} {{ a.currency }})
                  </option>
                }
              </select>
              @if (showError('sourceAccountId')) {
                <span class="field-error">Choose the account to send from.</span>
              }
            </label>

            <label>
              To account
              <select formControlName="destinationAccountId"
                      [class.invalid]="showError('destinationAccountId') || sameAccountError()">
                <option [ngValue]="null" disabled>Select destination account</option>
                @for (a of accounts(); track a.id) {
                  <option [ngValue]="a.id">{{ a.accountNumber }} · {{ a.ownerName }}</option>
                }
              </select>
              @if (showError('destinationAccountId')) {
                <span class="field-error">Choose the account to send to.</span>
              }
              @if (sameAccountError()) {
                <span class="field-error">Source and destination must be different accounts.</span>
              }
            </label>

            <label>
              <span>Amount @if (selectedSource(); as src) { <span class="muted">({{ src.currency }})</span> }</span>
              <input type="number" inputmode="decimal" min="0.01" step="0.01" placeholder="0.00"
                     formControlName="amount"
                     [class.invalid]="showError('amount') || insufficientFundsError()" />
              @if (showError('amount')) {
                <span class="field-error">
                  @if (form.controls.amount.hasError('required')) { Enter an amount. }
                  @else if (form.controls.amount.hasError('min')) { Amount must be greater than zero. }
                  @else if (form.controls.amount.hasError('moneyFormat')) { Use a positive amount with at most 2 decimal places. }
                </span>
              }
              @if (insufficientFundsError(); as src) {
                <span class="field-error">
                  Exceeds available balance of {{ src.balance | number: '1.2-2' }} {{ src.currency }}.
                </span>
              }
              @if (selectedSource(); as src) {
                <span class="hint">Available: {{ src.balance | number: '1.2-2' }} {{ src.currency }}</span>
              }
            </label>

            <div class="form-actions">
              <button type="submit" [disabled]="submitting()">
                @if (submitting()) { <span class="spinner small"></span> Sending… } @else { Transfer }
              </button>
              <button type="button" class="secondary" (click)="resetForm()" [disabled]="submitting()">Clear</button>
            </div>
          </form>
        }
      }
    }
  `,
})
export class TransferFormComponent implements OnInit {
  private readonly api = inject(ApiService);
  private readonly destroyRef = inject(DestroyRef);

  /** Optional ?from=<accountId> query param to preselect the source account. */
  @Input() from?: string;

  readonly state = signal<ViewState>('loading');
  readonly accounts = signal<Account[]>([]);
  readonly loadError = signal('');
  readonly submitting = signal(false);
  readonly serverError = signal<DisplayError | null>(null);
  readonly success = signal<Transfer | null>(null);

  /** Same key is reused if the user re-submits the same form (e.g. after a network error). */
  private pendingKey: string | null = null;

  readonly form = new FormGroup(
    {
      sourceAccountId: new FormControl<number | null>(null, Validators.required),
      destinationAccountId: new FormControl<number | null>(null, Validators.required),
      amount: new FormControl<number | null>(null, [Validators.required, Validators.min(0.01), moneyFormat]),
    },
    { validators: [this.differentAccounts(), this.withinBalance()] },
  );

  private readonly formValue = signal(this.form.getRawValue());

  readonly selectedSource = computed(() => {
    const id = this.formValue().sourceAccountId;
    return this.accounts().find((a) => a.id === id) ?? null;
  });

  ngOnInit(): void {
    this.form.valueChanges.pipe(takeUntilDestroyed(this.destroyRef)).subscribe(() => {
      this.formValue.set(this.form.getRawValue());
      // Any edit makes this a new transfer request, so it needs a new idempotency key.
      this.pendingKey = null;
      this.serverError.set(null);
    });
    this.loadAccounts();
  }

  loadAccounts(): void {
    this.state.set('loading');
    this.api.getAccounts().subscribe({
      next: (accounts) => {
        this.accounts.set(accounts);
        this.state.set('ready');
        this.preselectFromQuery();
        this.form.updateValueAndValidity(); // re-run the balance check with fresh balances
      },
      error: (err) => {
        this.loadError.set(toDisplayError(err).message);
        this.state.set('error');
      },
    });
  }

  submit(): void {
    if (this.submitting()) return;
    this.success.set(null);
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }

    const value = this.form.getRawValue();
    const idempotencyKey = (this.pendingKey ??= newIdempotencyKey());
    this.submitting.set(true);
    this.serverError.set(null);

    this.api
      .createTransfer(
        {
          sourceAccountId: value.sourceAccountId!,
          destinationAccountId: value.destinationAccountId!,
          amount: Number(value.amount),
        },
        idempotencyKey,
      )
      .subscribe({
        next: (response) => {
          this.submitting.set(false);
          this.success.set(response.body);
          this.pendingKey = null;
          this.form.controls.amount.reset(null, { emitEvent: false });
          this.form.markAsUntouched();
          this.refreshBalances();
        },
        error: (err) => {
          this.submitting.set(false);
          this.serverError.set(toDisplayError(err));
          // Balances may have changed underneath us (e.g. insufficient funds) — refresh them.
          this.refreshBalances();
        },
      });
  }

  resetForm(): void {
    this.form.reset({ sourceAccountId: null, destinationAccountId: null, amount: null });
    this.success.set(null);
    this.serverError.set(null);
  }

  showError(control: 'sourceAccountId' | 'destinationAccountId' | 'amount'): boolean {
    const c = this.form.controls[control];
    return c.invalid && (c.touched || c.dirty);
  }

  sameAccountError(): boolean {
    return this.form.hasError('sameAccount') && this.form.controls.destinationAccountId.touched;
  }

  /** Returns the source account when the amount exceeds its balance, for the message. */
  insufficientFundsError(): Account | null {
    return this.form.hasError('insufficientFunds') && (this.form.controls.amount.dirty || this.form.controls.amount.touched)
      ? this.selectedSource()
      : null;
  }

  labelOf(accountId: number): string {
    const a = this.accounts().find((x) => x.id === accountId);
    return a ? `${a.accountNumber} (${a.ownerName})` : `#${accountId}`;
  }

  private refreshBalances(): void {
    this.api.getAccounts().subscribe({
      next: (accounts) => {
        this.accounts.set(accounts);
        this.form.updateValueAndValidity({ emitEvent: false });
      },
      error: () => {
        /* keep showing the last known balances; the server re-checks funds anyway */
      },
    });
  }

  private preselectFromQuery(): void {
    const id = Number(this.from);
    if (this.from && this.accounts().some((a) => a.id === id) && this.form.controls.sourceAccountId.value === null) {
      this.form.controls.sourceAccountId.setValue(id);
    }
  }

  private differentAccounts(): ValidatorFn {
    return (group: AbstractControl): ValidationErrors | null => {
      const src = group.get('sourceAccountId')?.value;
      const dst = group.get('destinationAccountId')?.value;
      return src !== null && src !== undefined && src === dst ? { sameAccount: true } : null;
    };
  }

  /** Client-side convenience check only; the server is the source of truth for funds. */
  private withinBalance(): ValidatorFn {
    return (group: AbstractControl): ValidationErrors | null => {
      const src = group.get('sourceAccountId')?.value;
      const amount = Number(group.get('amount')?.value);
      const account = this.accounts?.().find((a) => a.id === src);
      return account && amount > 0 && amount > account.balance ? { insufficientFunds: true } : null;
    };
  }
}
