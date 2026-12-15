import { parseInline, parseMarkdown, toPlainText } from './markdown-lite';

/** Markdown restreint des textes de l'IA : structure produite, et contenu hostile laissé en texte brut. */
describe('markdown-lite', () => {
  it('reconnaît titres, paragraphes et listes', () => {
    const blocks = parseMarkdown(
      '## En bref\nStock correct.\nDeux alertes.\n\n### Détail\n- Vis M3\n* Écrous M4\nFin.',
    );

    expect(blocks).toEqual([
      { kind: 'heading', level: 2, segments: [{ text: 'En bref', bold: false }] },
      { kind: 'paragraph', segments: [{ text: 'Stock correct.\nDeux alertes.', bold: false }] },
      { kind: 'heading', level: 3, segments: [{ text: 'Détail', bold: false }] },
      {
        kind: 'list',
        items: [
          { segments: [{ text: 'Vis M3', bold: false }], children: [] },
          { segments: [{ text: 'Écrous M4', bold: false }], children: [] },
        ],
      },
      { kind: 'paragraph', segments: [{ text: 'Fin.', bold: false }] },
    ]);
  });

  it('range les puces indentées sous la puce qui les précède', () => {
    const text = (value: string) => [{ text: value, bold: false }];

    expect(parseMarkdown('- Quantités\n  - 810 pièces\n    - 11 bobines\n- Ruptures')).toEqual([
      {
        kind: 'list',
        items: [
          // La puce de troisième niveau est rangée au deuxième.
          { segments: text('Quantités'), children: [text('810 pièces'), text('11 bobines')] },
          { segments: text('Ruptures'), children: [] },
        ],
      },
    ]);
  });

  it('garde au premier niveau une liste entièrement indentée', () => {
    expect(parseMarkdown('  - Vis\n  - Écrous')).toEqual([
      {
        kind: 'list',
        items: [
          { segments: [{ text: 'Vis', bold: false }], children: [] },
          { segments: [{ text: 'Écrous', bold: false }], children: [] },
        ],
      },
    ]);
  });

  it('repère le gras et laisse un « ** » non fermé tel quel', () => {
    expect(parseInline('**Vis M3** : critique')).toEqual([
      { text: 'Vis M3', bold: true },
      { text: ' : critique', bold: false },
    ]);
    expect(parseInline('5 ** 2')).toEqual([{ text: '5 ** 2', bold: false }]);
  });

  it('laisse en texte brut ce qui n’est pas reconnu (titre « # », lien, tableau, code)', () => {
    const source = '# Titre\n[clic](https://exemple.be)\n| a | b |\n`code`';
    expect(parseMarkdown(source)).toEqual([
      { kind: 'paragraph', segments: [{ text: source, bold: false }] },
    ]);
  });

  it('garde le HTML et les liens javascript: comme du simple texte', () => {
    const blocks = parseMarkdown(
      '<script>alert(1)</script>\n- <img src=x onerror="alert(2)">\n[ici](javascript:alert(3))',
    );

    expect(blocks).toEqual([
      { kind: 'paragraph', segments: [{ text: '<script>alert(1)</script>', bold: false }] },
      {
        kind: 'list',
        items: [
          { segments: [{ text: '<img src=x onerror="alert(2)">', bold: false }], children: [] },
        ],
      },
      { kind: 'paragraph', segments: [{ text: '[ici](javascript:alert(3))', bold: false }] },
    ]);
  });

  it('accepte les fins de ligne Windows et un texte vide', () => {
    expect(parseMarkdown('## A\r\n- b')).toHaveLength(2);
    expect(parseMarkdown('')).toEqual([]);
  });

  it('donne un texte sans mise en forme pour les lecteurs d’écran', () => {
    expect(toPlainText('### Bilan\n- **Vis** : 3 pièces\n  - M3\n- Écrous')).toBe(
      'Bilan Vis : 3 pièces M3 Écrous',
    );
  });
});
