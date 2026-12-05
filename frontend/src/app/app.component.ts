import { Component } from '@angular/core';
import { RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';

@Component({
  selector: 'app-root',
  standalone: true,
  imports: [RouterOutlet, RouterLink, RouterLinkActive],
  template: `
    <header class="topbar">
      <div class="brand">Ledger <span>Operations</span></div>
      <nav>
        <a routerLink="/accounts" routerLinkActive="active">Accounts</a>
        <a routerLink="/transfer" routerLinkActive="active">New transfer</a>
      </nav>
    </header>
    <main class="container">
      <router-outlet />
    </main>
  `,
})
export class AppComponent {}
