/**
 * Modèles des rapports hebdomadaires, calqués exactement sur les DTO de /api/weekly-reports
 * (conception étape 8, §7.2). Le rapport est rédigé par l'IA à partir de chiffres calculés par le backend.
 */

/** Origine du rapport : génération automatique du lundi ou bouton « Générer » (mêmes valeurs que le backend). */
export type GenerationMode = 'SCHEDULED' | 'MANUAL';

/** Une ligne de GET /api/weekly-reports. */
export interface WeeklyReportSummary {
  id: number;
  /** Lundi de la semaine couverte ("YYYY-MM-DD"). */
  weekStart: string;
  /** Dimanche de la semaine couverte ("YYYY-MM-DD"). */
  weekEnd: string;
  /** Numéro de semaine ISO. */
  weekNumber: number;
  /** Date et heure au format ISO-8601. */
  generatedAt: string;
  generationMode: GenerationMode;
  /** Auteur d'une génération manuelle ; null pour une génération automatique ou un compte supprimé. */
  generatedByName: string | null;
  aiModel: string;
}

/** Réponse de GET /api/weekly-reports/{id} et de POST /api/weekly-reports/generate. */
export interface WeeklyReportDetail extends WeeklyReportSummary {
  /** Markdown restreint (titres, listes, gras), affiché par app-markdown-view. */
  content: string;
}

/** Colonne « Par » : « Automatique », le nom de l'auteur, ou un repli si son compte a été supprimé. */
export function generatedByLabel(report: WeeklyReportSummary): string {
  if (report.generationMode === 'SCHEDULED') {
    return 'Automatique';
  }
  return report.generatedByName ?? 'Compte supprimé';
}

/**
 * Fuseau de l'atelier. HYPOTHÈSE : identique à `app.time-zone` du backend (Europe/Brussels par défaut,
 * variable APP_TIME_ZONE), qui découpe les semaines du rapport. Si l'on change ce réglage côté serveur,
 * il faut changer cette constante aussi.
 */
export const WORKSHOP_TIME_ZONE = 'Europe/Brussels';

/**
 * Lundi ("YYYY-MM-DD") de la dernière semaine complète, celle que couvre « Générer le rapport » :
 * le lundi de la semaine en cours moins 7 jours, la date du jour étant lue dans le fuseau de l'atelier
 * (et non celui du navigateur), comme le fait le serveur. Sert à savoir si la génération remplacera
 * un rapport existant.
 */
export function lastCompletedWeekStart(
  now: Date = new Date(),
  timeZone = WORKSHOP_TIME_ZONE,
): string {
  // Date du calendrier dans le fuseau de l'atelier (« en-CA » donne des nombres, sans nom de mois).
  const parts = new Intl.DateTimeFormat('en-CA', {
    timeZone,
    year: 'numeric',
    month: 'numeric',
    day: 'numeric',
  }).formatToParts(now);
  const part = (type: Intl.DateTimeFormatPartTypes) =>
    Number(parts.find((item) => item.type === type)?.value);
  // Calculs en UTC sur cette date : le fuseau du navigateur n'intervient plus.
  const monday = new Date(Date.UTC(part('year'), part('month') - 1, part('day')));
  const daysSinceMonday = (monday.getUTCDay() + 6) % 7;
  monday.setUTCDate(monday.getUTCDate() - daysSinceMonday - 7);
  return monday.toISOString().slice(0, 10);
}
