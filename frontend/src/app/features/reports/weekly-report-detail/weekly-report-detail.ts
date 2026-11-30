import { DatePipe } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { MatIconModule } from '@angular/material/icon';
import { ActivatedRoute, RouterLink } from '@angular/router';

import { MarkdownView } from '../../../shared/components/markdown-view/markdown-view';
import { PageHeader } from '../../../shared/components/page-header/page-header';
import { EmptyState, ErrorState, LoadingState } from '../../../shared/components/states/states';
import { getErrorMessage } from '../../../shared/models/api-error';
import { generatedByLabel, WeeklyReportDetail } from '../../../shared/models/weekly-report';
import { WeeklyReportService } from '../weekly-report.service';

/**
 * Détail d'un rapport hebdomadaire (deux rôles) : le texte rédigé par l'IA, affiché sans HTML
 * (app-markdown-view), avec le rappel qu'il faut le vérifier avant toute décision.
 */
@Component({
  selector: 'app-weekly-report-detail',
  imports: [
    DatePipe,
    RouterLink,
    MatIconModule,
    EmptyState,
    ErrorState,
    LoadingState,
    MarkdownView,
    PageHeader,
  ],
  templateUrl: './weekly-report-detail.html',
  styleUrl: './weekly-report-detail.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class WeeklyReportDetailPage {
  private readonly reportService = inject(WeeklyReportService);

  /** Identifiant lu dans l'URL /reports/:id ; NaN si l'URL est fantaisiste (traité comme « introuvable »). */
  private readonly reportId = Number(inject(ActivatedRoute).snapshot.paramMap.get('id'));

  readonly report = signal<WeeklyReportDetail | null>(null);
  readonly loadError = signal<string | null>(null);
  readonly notFound = signal(false);

  constructor() {
    this.loadReport();
  }

  loadReport(): void {
    this.loadError.set(null);
    if (!Number.isInteger(this.reportId)) {
      this.notFound.set(true);
      return;
    }
    this.reportService.getById(this.reportId).subscribe({
      next: (report) => this.report.set(report),
      error: (error: unknown) => {
        if (error instanceof HttpErrorResponse && error.status === 404) {
          this.notFound.set(true);
        } else {
          this.loadError.set(getErrorMessage(error));
        }
      },
    });
  }

  generatedBy(report: WeeklyReportDetail): string {
    return generatedByLabel(report);
  }
}
