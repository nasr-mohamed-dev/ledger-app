import { Component, OnInit, inject, signal } from '@angular/core';
import { DecimalPipe } from '@angular/common';
import { FormControl, FormGroup, ReactiveFormsModule, Validators } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { ApiService } from '../core/api.service';
import { DisplayError, toDisplayError } from '../core/errors';
import { Account, ViewState } from '../core/models';

@Component({
  selector: 'app-accounts-list',
  standalone: true,
  imports: [RouterLink, DecimalPipe, ReactiveFormsModule],
  template: `
    <div class="page-head">
      <h1>Accounts</h1>
      <div class="form-actions">
        <button type="button" (click)="toggleCreate()" [disabled]="creating()">
          {{ showCreate() ? 'Cancel' : '+ New account' }}
        </button>
        <button type="button" class="secondary" (click)="load()" [disabled]="state() === 'loading'">Refresh</button>
      </div>
    </div>

    @if (created(); as acc) {
      <div class="banner success" role="status">
        Account <strong class="mono">{{ acc.accountNumber }}</strong> opened for {{ acc.ownerName }}
        with {{ acc.balance | number: '1.2-2' }} {{ acc.currency }}.
      </div>
    }

    @if (showCreate()) {
      @if (createError(); as err) {
        <div class="banner error" role="alert"><strong>Couldn't open account.</strong> {{ err.message }}</div>
      }
      <form class="card form create-form" [formGroup]="createForm" (ngSubmit)="create()" novalidate>
        <label>
          Owner name
          <input type="text" maxlength="120" placeholder="e.g. Nasr Mohamed" formControlName="ownerName"
                 [class.invalid]="showCreateError('ownerName')" />
          @if (showCreateError('ownerName')) {
            <span class="field-error">Enter the owner's name.</span>
          }
        </label>
        <label>
          Opening balance <span class="muted">(EGP)</span>
          <input type="number" inputmode="decimal" min="0" step="0.01" placeholder="0.00"
                 formControlName="openingBalance" [class.invalid]="showCreateError('openingBalance')" />
          @if (showCreateError('openingBalance')) {
            <span class="field-error">Use 0 or a positive amount with at most 2 decimal places.</span>
          }
          <span class="hint">Recorded as an "Opening balance" credit in the account's history.</span>
        </label>
        <div class="form-actions">
          <button type="submit" [disabled]="creating()">
            @if (creating()) { <span class="spinner small"></span> Opening… } @else { Open account }
          </button>
        </div>
      </form>
    }

    @switch (state()) {
      @case ('loading') {
        <div class="state" role="status"><span class="spinner"></span> Loading accounts…</div>
      }
      @case ('error') {
        <div class="state error" role="alert">
          <p>Couldn't load accounts. {{ error() }}</p>
          <button type="button" (click)="load()">Try again</button>
        </div>
      }
      @case ('ready') {
        @if (accounts().length === 0) {
          <div class="state empty">
            <p>No accounts found.</p>
            <p class="muted">Run the backend with its seed script to create sample accounts.</p>
          </div>
        } @else {
          <div class="card table-wrap">
            <table>
              <thead>
                <tr>
                  <th>Account</th>
                  <th>Owner</th>
                  <th class="num">Balance</th>
                  <th></th>
                </tr>
              </thead>
              <tbody>
                @for (a of accounts(); track a.id) {
                  <tr>
                    <td class="mono">{{ a.accountNumber }}</td>
                    <td>{{ a.ownerName }}</td>
                    <td class="num" [class.zero]="a.balance === 0">
                      {{ a.balance | number: '1.2-2' }} <span class="muted">{{ a.currency }}</span>
                    </td>
                    <td class="actions">
                      <a [routerLink]="['/accounts', a.id, 'transactions']">History</a>
                      <a [routerLink]="['/transfer']" [queryParams]="{ from: a.id }">Transfer</a>
                    </td>
                  </tr>
                }
              </tbody>
            </table>
          </div>
        }
      }
    }
  `,
})
export class AccountsListComponent implements OnInit {
  private readonly api = inject(ApiService);

  readonly state = signal<ViewState>('loading');
  readonly accounts = signal<Account[]>([]);
  readonly error = signal('');

  // ---- extra feature: open a new account
  readonly showCreate = signal(false);
  readonly creating = signal(false);
  readonly createError = signal<DisplayError | null>(null);
  readonly created = signal<Account | null>(null);

  readonly createForm = new FormGroup({
    ownerName: new FormControl('', { nonNullable: true, validators: [Validators.required, Validators.pattern(/\S/)] }),
    openingBalance: new FormControl<number | null>(0, [
      Validators.required,
      Validators.min(0),
      Validators.pattern(/^\d+(\.\d{1,2})?$/),
    ]),
  });

  ngOnInit(): void {
    this.load();
  }

  load(): void {
    this.state.set('loading');
    this.api.getAccounts().subscribe({
      next: (accounts) => {
        this.accounts.set(accounts);
        this.state.set('ready');
      },
      error: (err) => {
        this.error.set(toDisplayError(err).message);
        this.state.set('error');
      },
    });
  }

  toggleCreate(): void {
    this.showCreate.update((v) => !v);
    this.created.set(null);
    this.createError.set(null);
    this.createForm.reset({ ownerName: '', openingBalance: 0 });
  }

  showCreateError(name: 'ownerName' | 'openingBalance'): boolean {
    const c = this.createForm.controls[name];
    return c.invalid && (c.touched || c.dirty);
  }

  create(): void {
    if (this.creating()) return;
    if (this.createForm.invalid) {
      this.createForm.markAllAsTouched();
      return;
    }
    const value = this.createForm.getRawValue();
    this.creating.set(true);
    this.createError.set(null);
    this.api.createAccount({ ownerName: value.ownerName.trim(), openingBalance: Number(value.openingBalance) }).subscribe({
      next: (account) => {
        this.creating.set(false);
        this.created.set(account);
        this.showCreate.set(false);
        this.load();
      },
      error: (err) => {
        this.creating.set(false);
        this.createError.set(toDisplayError(err));
      },
    });
  }
}
