import { HttpClient, HttpErrorResponse, HttpParams } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { catchError, from, map, Observable } from 'rxjs';

import { Page } from '../../shared/models/page';
import {
  AddPurchaseOrderLineRequest,
  CreatePurchaseOrderRequest,
  ProposalResult,
  PurchaseOrderDetail,
  PurchaseOrderFilter,
  PurchaseOrderSummary,
  ReceptionRequest,
  RejectPurchaseOrderRequest,
  UpdatePurchaseOrderLineRequest,
} from '../../shared/models/purchase-order';
import { fileNameFromContentDisposition } from '../../shared/utils/save-file';

const API_URL = '/api/purchase-orders';

/** Fichier PDF reçu du serveur, prêt à être enregistré avec saveFile. */
export interface PdfFile {
  blob: Blob;
  fileName: string;
}

/**
 * Avec responseType 'blob', le corps d'une erreur (ex. 409) arrive lui aussi sous forme de Blob :
 * getErrorMessage n'y trouverait pas le message du backend. On relit donc ce Blob en JSON et on
 * renvoie une erreur HTTP au format habituel. Toute autre erreur est relancée telle quelle.
 */
async function readBlobError(error: unknown): Promise<never> {
  if (!(error instanceof HttpErrorResponse) || !(error.error instanceof Blob)) {
    throw error;
  }
  let body: unknown = null;
  try {
    body = JSON.parse(await error.error.text());
  } catch {
    // Corps illisible (ex. page d'erreur HTML d'un proxy) : getErrorMessage affichera le message générique.
  }
  throw new HttpErrorResponse({
    error: body,
    status: error.status,
    statusText: error.statusText,
    headers: error.headers,
    url: error.url ?? undefined,
  });
}

/**
 * Accès à l'API des bons de commande (ouverte aux deux rôles, sauf approuver, refuser et annuler).
 * Toutes les actions sur un bon renvoient son détail à jour : la page n'a qu'à le réafficher.
 * Les règles (brouillon modifiable, validation, approbation, annulation, réception) sont vérifiées par
 * le backend : 409 si le statut ne permet pas l'action, 403 si le rôle ne le permet pas.
 */
@Injectable({ providedIn: 'root' })
export class PurchaseOrderService {
  private readonly http = inject(HttpClient);

  /**
   * Une page de bons, du plus récent au plus ancien (tri fait par le serveur).
   * Seuls les critères renseignés sont envoyés : sans statut ni recherche, le serveur renvoie tous les bons.
   */
  getPage(filter: PurchaseOrderFilter): Observable<Page<PurchaseOrderSummary>> {
    let params = new HttpParams().set('page', filter.page).set('size', filter.size);
    if (filter.status !== null) {
      params = params.set('status', filter.status);
    }
    const search = filter.search.trim();
    if (search !== '') {
      params = params.set('search', search);
    }
    return this.http.get<Page<PurchaseOrderSummary>>(API_URL, { params });
  }

  getById(id: number): Observable<PurchaseOrderDetail> {
    return this.http.get<PurchaseOrderDetail>(`${API_URL}/${id}`);
  }

  /** Crée des brouillons, un par fournisseur, pour les produits à commander selon les prévisions. */
  generateProposals(): Observable<ProposalResult> {
    return this.http.post<ProposalResult>(`${API_URL}/proposals`, null);
  }

  /** Crée un brouillon vide pour ce fournisseur. */
  create(request: CreatePurchaseOrderRequest): Observable<PurchaseOrderDetail> {
    return this.http.post<PurchaseOrderDetail>(API_URL, request);
  }

  addLine(orderId: number, request: AddPurchaseOrderLineRequest): Observable<PurchaseOrderDetail> {
    return this.http.post<PurchaseOrderDetail>(`${API_URL}/${orderId}/lines`, request);
  }

  updateLine(
    orderId: number,
    lineId: number,
    request: UpdatePurchaseOrderLineRequest,
  ): Observable<PurchaseOrderDetail> {
    return this.http.put<PurchaseOrderDetail>(`${API_URL}/${orderId}/lines/${lineId}`, request);
  }

  deleteLine(orderId: number, lineId: number): Observable<PurchaseOrderDetail> {
    return this.http.delete<PurchaseOrderDetail>(`${API_URL}/${orderId}/lines/${lineId}`);
  }

  /** Le backend fixe alors la date de livraison prévue (aujourd'hui + délai du bon, celui de sa ligne la plus longue). */
  validate(id: number): Observable<PurchaseOrderDetail> {
    return this.http.post<PurchaseOrderDetail>(`${API_URL}/${id}/validate`, null);
  }

  /** Réservé au responsable (403 pour un magasinier). */
  cancel(id: number): Observable<PurchaseOrderDetail> {
    return this.http.post<PurchaseOrderDetail>(`${API_URL}/${id}/cancel`, null);
  }

  // --- Circuit d'approbation (bon au-delà du seuil) ---

  /** Brouillon au-delà du seuil → « à approuver » (409 si le total ne dépasse pas le seuil). */
  submit(id: number): Observable<PurchaseOrderDetail> {
    return this.http.post<PurchaseOrderDetail>(`${API_URL}/${id}/submit`, null);
  }

  /** Retire la demande avant la décision : le bon redevient un brouillon modifiable. */
  withdraw(id: number): Observable<PurchaseOrderDetail> {
    return this.http.post<PurchaseOrderDetail>(`${API_URL}/${id}/withdraw`, null);
  }

  /** Réservé au responsable : le bon est validé (date de livraison prévue fixée par le backend). */
  approve(id: number): Observable<PurchaseOrderDetail> {
    return this.http.post<PurchaseOrderDetail>(`${API_URL}/${id}/approve`, null);
  }

  /** Réservé au responsable : le bon revient en brouillon, avec le motif affiché au magasinier. */
  reject(id: number, request: RejectPurchaseOrderRequest): Observable<PurchaseOrderDetail> {
    return this.http.post<PurchaseOrderDetail>(`${API_URL}/${id}/reject`, request);
  }

  /**
   * Enregistre une livraison (éventuellement partielle) : chaque ligne envoyée crée une entrée de stock.
   * Le bon passe à « Reçu » si tout est arrivé, sinon à « Reçu partiellement ».
   */
  receive(id: number, request: ReceptionRequest): Observable<PurchaseOrderDetail> {
    return this.http.post<PurchaseOrderDetail>(`${API_URL}/${id}/receptions`, request);
  }

  /** Solde un bon reçu partiellement : le reste ne sera plus attendu (ni compté « en commande »). */
  close(id: number): Observable<PurchaseOrderDetail> {
    return this.http.post<PurchaseOrderDetail>(`${API_URL}/${id}/close`, null);
  }

  /** Suppression définitive, possible uniquement pour un brouillon. */
  delete(id: number): Observable<void> {
    return this.http.delete<void>(`${API_URL}/${id}`);
  }

  /**
   * Télécharge le PDF du bon (disponible pour un bon validé, reçu partiellement, reçu ou soldé ;
   * 409 pour un brouillon ou un bon annulé). `observe: 'response'` donne accès aux en-têtes,
   * donc au nom de fichier choisi par le serveur ; `fallbackName` sert s'il est absent.
   */
  getPdf(id: number, fallbackName: string): Observable<PdfFile> {
    return this.http.get(`${API_URL}/${id}/pdf`, { observe: 'response', responseType: 'blob' }).pipe(
      map((response) => ({
        blob: response.body ?? new Blob(),
        fileName: fileNameFromContentDisposition(response.headers.get('Content-Disposition'), fallbackName),
      })),
      catchError((error: unknown) => from(readBlobError(error))),
    );
  }
}
