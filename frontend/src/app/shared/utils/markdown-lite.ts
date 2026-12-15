/**
 * Petit analyseur de Markdown « restreint » pour les textes rédigés par l'IA (réponses de l'assistant,
 * rapports hebdomadaires). Il ne produit PAS de HTML : il renvoie une structure (blocs et segments de texte)
 * que app-markdown-view affiche par interpolation Angular ({{ }}), qui échappe tout.
 * Un `<script>` ou un `<img onerror>` renvoyé par le modèle s'affiche donc comme du texte, sans
 * innerHTML ni bypassSecurityTrust, et sans dépendance (conception étape 8, §6.5).
 *
 * Syntaxe reconnue :
 * - titres « ## » et « ### » ;
 * - listes à puces « - » (et « * », que certains modèles utilisent malgré la consigne), avec un niveau de
 *   sous-liste pour les puces indentées ;
 * - gras « **…** » ;
 * - paragraphes séparés par une ligne vide (les retours à la ligne internes sont conservés).
 * Tout le reste (liens, tableaux, code, HTML…) reste du texte brut.
 */

/** Morceau de texte d'une ligne, en gras ou non. */
export interface MarkdownSegment {
  text: string;
  bold: boolean;
}

/** Puce d'une liste, avec ses sous-puces (un seul niveau : une puce plus profonde y est rangée aussi). */
export interface MarkdownListItem {
  segments: MarkdownSegment[];
  children: MarkdownSegment[][];
}

export type MarkdownBlock =
  | { kind: 'heading'; level: 2 | 3; segments: MarkdownSegment[] }
  | { kind: 'paragraph'; segments: MarkdownSegment[] }
  | { kind: 'list'; items: MarkdownListItem[] };

const HEADING = /^(#{2,3})\s+(.*)$/;
const LIST_ITEM = /^(\s*)[-*]\s+(.*)$/;
const BOLD = /\*\*(.+?)\*\*/g;

/** Découpe le texte en blocs, ligne par ligne. */
export function parseMarkdown(source: string): MarkdownBlock[] {
  const blocks: MarkdownBlock[] = [];
  // Lignes du paragraphe en cours, regroupées jusqu'à la ligne vide (ou au titre, à la liste) qui le termine.
  let paragraphLines: string[] = [];
  let list: MarkdownListItem[] | null = null;
  // Indentation de la première puce : une puce plus décalée qu'elle est une sous-puce.
  let listIndent = 0;

  const closeOpenBlocks = (): void => {
    if (paragraphLines.length > 0) {
      blocks.push({ kind: 'paragraph', segments: parseInline(paragraphLines.join('\n')) });
      paragraphLines = [];
    }
    list = null;
  };

  for (const line of source.split(/\r?\n/)) {
    const heading = HEADING.exec(line);
    const listItem = LIST_ITEM.exec(line);
    if (line.trim() === '') {
      closeOpenBlocks();
    } else if (heading) {
      closeOpenBlocks();
      blocks.push({
        kind: 'heading',
        level: heading[1].length as 2 | 3,
        segments: parseInline(heading[2]),
      });
    } else if (listItem) {
      if (list === null) {
        closeOpenBlocks();
        list = [];
        listIndent = listItem[1].length;
        blocks.push({ kind: 'list', items: list });
      }
      const segments = parseInline(listItem[2]);
      const parent = list.at(-1);
      if (parent && listItem[1].length > listIndent) {
        parent.children.push(segments);
      } else {
        list.push({ segments, children: [] });
      }
    } else {
      // Une ligne ordinaire après une liste commence un nouveau paragraphe.
      list = null;
      paragraphLines.push(line.trim());
    }
  }
  closeOpenBlocks();
  return blocks;
}

/** Repère le gras « **…** » ; un « ** » sans fermeture reste tel quel dans le texte. */
export function parseInline(text: string): MarkdownSegment[] {
  const segments: MarkdownSegment[] = [];
  let position = 0;
  for (const match of text.matchAll(BOLD)) {
    pushSegment(segments, text.slice(position, match.index), false);
    pushSegment(segments, match[1], true);
    position = match.index + match[0].length;
  }
  pushSegment(segments, text.slice(position), false);
  return segments;
}

/** Texte sans mise en forme (annonce aux lecteurs d'écran) : les blocs séparés par une espace. */
export function toPlainText(source: string): string {
  return parseMarkdown(source)
    .flatMap((block) =>
      block.kind === 'list'
        ? block.items.flatMap((item) => [item.segments, ...item.children])
        : [block.segments],
    )
    .map((segments) => segments.map((segment) => segment.text).join(''))
    .join(' ');
}

function pushSegment(segments: MarkdownSegment[], text: string, bold: boolean): void {
  if (text !== '') {
    segments.push({ text, bold });
  }
}
