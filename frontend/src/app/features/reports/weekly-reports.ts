import { DatePipe } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  computed,
  DestroyRef,
  inject,
  signal,
} from '@angular/core';
import { takeUntilDestroyed, toObservable } from '@angular/core/rxjs-interop';
import { MatButtonModule } from '@angular/material/button';
import { MatDialog } from '@angular/material/dialog';
import { MatIconModule } from '@angular/material/icon';
import { MatPaginatorModule, PageEvent } from '@angular/material/paginator';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { MatTableModule } from '@angular/material/table';
import { MatTooltipModule } from '@angular/material/tooltip';
import { Router, RouterLink } from '@angular/router';
import { catchError, filter, of, switchMap, tap } from 'rxjs';

import {
  ConfirmDialog,
  ConfirmDialogData,
} from '../../shared/components/confirm-dialog/confirm-dialog';
import { PageHeader } from '../../shared/components/page-header/page-header';
import { EmptyState, ErrorState, LoadingState } from '../../shared/components/states/states';
import { getErrorMessage } from '../../shared/models/api-error';
import {
  aiErrorMessage,
  AssistantStatus,
  currentProviderName,
} from '../../shared/models/assistant';
import { emptyPage } from '../../shared/models/page';
import {
  generatedByLabel,
  lastCompletedWeekStart,
  WeeklyReportSummary,
} from '../../shared/models/weekly-report';
import { ToastService } from '../../shared/services/toast.service';
import { AssistantService } from '../assistant/assistant.service';
import { WeeklyReportService } from './weekly-report.service';

const DEFAULT_PAGE_SIZE = 20;

/** Critères de la liste paginée par le serveur. */
interface ReportQuery {
  page: number;
  size: number;
}

/**
 * Page « Rapports hebdomadaires » (deux rôles) : liste paginée des rapports, la semaine la plus récente
 * d'abord, et génération à la demande du rapport de la semaine dernière (rédigé par l'IA, jusqu'à 90 s).
 * Le bouton est désactivé si l'assistant IA n'est pas configuré (d'après /api/assistant/status).
 */
@Component({
  selector: 'app-weekly-reports',
  imports: [
    DatePipe,
    RouterLink,
    MatButtonModule,
    MatIconModule,
    MatPaginatorModule,
    MatProgressBarModule,
    MatTableModule,
    MatTooltipModule,
    EmptyState,
    ErrorState,
    LoadingState,
    PageHeader,
  ],
  templateUrl: './weekly-reports.html',
  styleUrl: './weekly-reports.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class WeeklyReports {
  private readonly reportService = inject(WeeklyReportService);
  private readonly assistantService = inject(AssistantService);
  private readonly dialog = inject(MatDialog);
  private readonly toast = inject(ToastService);
  private readonly router = inject(Router);
  private readonly destroyRef = inject(DestroyRef);

  /** Ordre des colonnes affichées par mat-table. */
  readonly columns = ['week', 'period', 'generatedAt', 'generatedBy', 'aiModel'];
  readonly pageSizeOptions = [10, 20, 50];

  readonly query = signal<ReportQuery>({ page: 0, size: DEFAULT_PAGE_SIZE });
  readonly reports = signal<WeeklyReportSummary[]>([]);
  readonly totalElements = signal(0);
  readonly loading = signal(false);
  readonly loadError = signal<string | null>(null);

  /** Null tant que le statut n'est pas connu, ou s'il n'a pas pu être lu : le bouton reste alors actif. */
  private readonly status = signal<AssistantStatus | null>(null);
  readonly notConfigured = computed(() => this.status()?.configured === false);
  /** Fournisseur d'IA en vigueur (choisi par le responsable), rappelé sous le bouton « Générer ». */
  readonly providerName = computed(() => {
    const status = this.status();
    return status?.configured ? currentProviderName(status) : null;
  });
  /** Vérification, avant de générer, qu'un rapport existe déjà pour la semaine (courte requête). */
  readonly checking = signal(false);
  readonly generating = signal(false);
  /** Échec de la dernière génération, affiché au-dessus du tableau jusqu'à la suivante. */
  readonly generateError = signal<string | null>(null);

  constructor() {
    this.assistantService.getStatus().subscribe({
      next: (status) => this.status.set(status),
      // Statut illisible : on laisse essayer, le serveur expliquera lui-même un éventuel refus.
      error: () => this.status.set(null),
    });

    // switchMap annule la requête précédente encore en cours (changement rapide de page).
    toObservable(this.query)
      .pipe(
        tap(() => this.startLoading()),
        switchMap((query) =>
          this.reportService.getPage(query.page, query.size).pipe(
            catchError((error: unknown) => {
              this.loadError.set(getErrorMessage(error));
              return of(emptyPage<WeeklyReportSummary>(query.size));
            }),
          ),
        ),
        takeUntilDestroyed(),
      )
      .subscribe((page) => {
        this.reports.set(page.content);
        this.totalElements.set(page.totalElements);
        this.loading.set(false);
      });
  }

  /** Recharge avec les mêmes critères : un nouvel objet suffit à relancer la requête. */
  reload(): void {
    this.query.update((query) => ({ ...query }));
  }

  onPage(event: PageEvent): void {
    this.query.set({ page: event.pageIndex, size: event.pageSize });
  }

  generatedBy(report: WeeklyReportSummary): string {
    return generatedByLabel(report);
  }

  openReport(report: WeeklyReportSummary): void {
    this.router.navigate(['/reports', report.id]);
  }

  /**
   * La génération remplace le rapport de la semaine dernière s'il existe déjà : on demande alors
   * confirmation. La vérification ne dépend pas de la page affichée : on relit le rapport le plus récent
   * (la liste est triée par semaine décroissante, il est donc seul sur la page 0 de taille 1).
   */
  generate(): void {
    this.checking.set(true);
    this.generateError.set(null);
    this.reportService
      .getPage(0, 1)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (page) => {
          this.checking.set(false);
          const latest = page.content[0];
          if (latest?.weekStart === lastCompletedWeekStart()) {
            this.confirmReplacement(latest);
          } else {
            this.startGeneration();
          }
        },
        error: (error: unknown) => {
          this.checking.set(false);
          this.generateError.set(getErrorMessage(error));
        },
      });
  }

  private confirmReplacement(existing: WeeklyReportSummary): void {
    const data: ConfirmDialogData = {
      title: 'Remplacer le rapport ?',
      message: `Remplacer le rapport de la semaine ${existing.weekNumber} ? Le texte actuel sera remplacé par une nouvelle rédaction.`,
      confirmLabel: 'Remplacer',
      danger: false,
    };
    this.dialog
      .open(ConfirmDialog, { data })
      .afterClosed()
      .pipe(filter(Boolean))
      .subscribe(() => this.startGeneration());
  }

  private startGeneration(): void {
    this.generating.set(true);
    this.generateError.set(null);
    // Abandon si l'on quitte la page : sinon la fin de la génération y ramènerait l'utilisateur d'office.
    // Le serveur termine quand même ; le rapport apparaîtra dans la liste.
    this.reportService
      .generate()
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (report) => {
          this.generating.set(false);
          this.toast.success('Rapport généré.');
          this.router.navigate(['/reports', report.id]);
        },
        error: (error: unknown) => {
          this.generating.set(false);
          this.generateError.set(aiErrorMessage(error));
        },
      });
  }

  private startLoading(): void {
    this.loadError.set(null);
    this.loading.set(true);
  }
}
