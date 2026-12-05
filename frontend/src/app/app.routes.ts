import { Routes } from '@angular/router';
import { AccountsListComponent } from './accounts/accounts-list.component';
import { TransferFormComponent } from './transfer/transfer-form.component';
import { TransactionsComponent } from './transactions/transactions.component';

export const routes: Routes = [
  { path: '', pathMatch: 'full', redirectTo: 'accounts' },
  { path: 'accounts', component: AccountsListComponent, title: 'Accounts' },
  { path: 'accounts/:id/transactions', component: TransactionsComponent, title: 'Transactions' },
  { path: 'transfer', component: TransferFormComponent, title: 'New transfer' },
  { path: '**', redirectTo: 'accounts' },
];
