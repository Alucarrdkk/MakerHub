/**
 * Enregistrement d'un fichier reçu par HttpClient (ex. le PDF d'un bon de commande).
 * Un simple lien <a href="/api/..."> ne convient pas : il n'enverrait pas l'en-tête Authorization
 * ajouté par l'intercepteur. On télécharge donc le fichier en Blob, puis on le donne au navigateur.
 */

/**
 * Nom du fichier annoncé par le serveur dans l'en-tête Content-Disposition
 * (ex. `attachment; filename="BC-2026-0001.pdf"`), ou `fallback` s'il est absent.
 */
export function fileNameFromContentDisposition(header: string | null, fallback: string): string {
  const match = header?.match(/filename="?([^";]+)"?/i);
  return match ? match[1].trim() : fallback;
}

/**
 * Déclenche l'enregistrement du fichier : un lien temporaire pointant sur le Blob est « cliqué »,
 * puis l'URL est libérée pour ne pas garder le fichier en mémoire.
 */
export function saveFile(blob: Blob, fileName: string): void {
  const url = URL.createObjectURL(blob);
  const link = document.createElement('a');
  link.href = url;
  link.download = fileName;
  link.click();
  // Libération différée : certains navigateurs lisent l'URL juste après le clic, pas pendant.
  setTimeout(() => URL.revokeObjectURL(url));
}
