import { fileNameFromContentDisposition } from './save-file';

/** Lecture du nom de fichier proposé par le serveur. */
describe('fileNameFromContentDisposition', () => {
  it('lit le nom, avec ou sans guillemets', () => {
    expect(fileNameFromContentDisposition('attachment; filename="BC-2026-0001.pdf"', 'x.pdf')).toBe(
      'BC-2026-0001.pdf',
    );
    expect(fileNameFromContentDisposition('attachment; filename=BC-2026-0002.pdf', 'x.pdf')).toBe(
      'BC-2026-0002.pdf',
    );
  });

  it('utilise le nom de secours sans en-tête exploitable', () => {
    expect(fileNameFromContentDisposition(null, 'BC.pdf')).toBe('BC.pdf');
    expect(fileNameFromContentDisposition('attachment', 'BC.pdf')).toBe('BC.pdf');
  });
});
