import { TestBed } from '@angular/core/testing';

import { MarkdownView } from './markdown-view';

/** Rendu réel dans le DOM : mise en forme attendue, et aucun élément créé à partir du texte de l'IA. */
describe('MarkdownView', () => {
  function render(content: string): HTMLElement {
    const fixture = TestBed.createComponent(MarkdownView);
    fixture.componentRef.setInput('content', content);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  it('affiche titres, listes et gras sans espace parasite', () => {
    const element = render('## En bref\n- **Vis M3**, critique');

    expect(element.querySelector('h2')?.textContent).toBe('En bref');
    expect(element.querySelector('li')?.textContent).toBe('Vis M3, critique');
    expect(element.querySelector('li strong')?.textContent).toBe('Vis M3');
  });

  it('affiche une sous-liste à l’intérieur de sa puce', () => {
    const element = render('- **Quantités :**\n  - 810 pièces\n  - 11 bobines\n- Ruptures');

    expect(element.querySelectorAll(':scope > ul > li')).toHaveLength(2);
    const nested = element.querySelectorAll(':scope > ul > li:first-child > ul > li');
    expect([...nested].map((item) => item.textContent)).toEqual(['810 pièces', '11 bobines']);
  });

  it('affiche le HTML hostile comme du texte, sans créer de balise', () => {
    const element = render(
      '<script>alert(1)</script> <img src=x onerror="alert(2)"> [ici](javascript:alert(3))',
    );

    expect(element.querySelector('script, img, a')).toBeNull();
    expect(element.textContent).toContain('<script>alert(1)</script>');
    expect(element.textContent).toContain('javascript:alert(3)');
  });
});
