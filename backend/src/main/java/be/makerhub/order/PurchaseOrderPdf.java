package be.makerhub.order;

/**
 * PDF généré pour un bon de commande, avec le nom de fichier proposé au téléchargement (ex. BC-2026-0001.pdf).
 */
public record PurchaseOrderPdf(String fileName, byte[] content) {
}
