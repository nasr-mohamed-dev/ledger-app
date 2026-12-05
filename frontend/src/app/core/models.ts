export interface Account {
  id: number;
  accountNumber: string;
  ownerName: string;
  currency: string;
  balance: number;
}

export type EntryType = 'DEBIT' | 'CREDIT';

export interface Transaction {
  id: number;
  transferId: string | null;
  type: EntryType;
  amount: number;
  balanceAfter: number;
  counterpartyAccountId: number | null;
  description: string | null;
  createdAt: string;
}

export interface Page<T> {
  content: T[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
}

export interface CreateAccountRequest {
  ownerName: string;
  openingBalance: number;
}

export interface TransferRequest {
  sourceAccountId: number;
  destinationAccountId: number;
  amount: number;
}

export interface Transfer {
  id: string;
  sourceAccountId: number;
  destinationAccountId: number;
  amount: number;
  createdAt: string;
}

/** The RFC 7807 problem body the backend returns for every error. */
export interface ApiProblem {
  status?: number;
  title?: string;
  detail?: string;
  code?: string;
  errors?: Record<string, string>;
}

/** Loading / ready / error lifecycle shared by every view. */
export type ViewState = 'loading' | 'ready' | 'error';
