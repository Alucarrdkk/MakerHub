package be.makerhub.order;

import static be.makerhub.common.FrenchFormat.amount;
import static be.makerhub.common.FrenchFormat.date;
import static be.makerhub.common.FrenchFormat.quantity;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import org.openpdf.text.Chunk;
import org.openpdf.text.Document;
import org.openpdf.text.Element;
import org.openpdf.text.Font;
import org.openpdf.text.PageSize;
import org.openpdf.text.Paragraph;
import org.openpdf.text.Phrase;
import org.openpdf.text.Rectangle;
import org.openpdf.text.pdf.BaseFont;
import org.openpdf.text.pdf.ColumnText;
import org.openpdf.text.pdf.PdfContentByte;
import org.openpdf.text.pdf.PdfPCell;
import org.openpdf.text.pdf.PdfPTable;
import org.openpdf.text.pdf.PdfWriter;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import be.makerhub.company.CompanyIdentity;
import be.makerhub.company.CompanyProfileService;
import be.makerhub.product.Product;
import be.makerhub.supplier.Supplier;
import be.makerhub.user.User;

/**
 * Export d'un bon de commande en PDF (bibliothèque OpenPDF), le document envoyé au fournisseur.
 *
 * Mise en page A4 aux couleurs de l'application, de haut en bas :
 * 1. bandeau bleu nuit pleine largeur (nom de l'entreprise et son adresse, « Bon de commande », référence) et
 *    filet orange ;
 * 2. chiffres clés : date de validation, livraison prévue (mise en évidence), délai de livraison ;
 * 3. cartes émetteur (fiche de l'entreprise, auteur du bon) et fournisseur (coordonnées) ;
 * 4. tableau des lignes numérotées, avec le conditionnement sous la quantité et le taux de TVA de chaque ligne ;
 * 5. total HTVA, TVA indicative par taux présent dans le bon, et total TVAC (voir IndicativeVat), à côté d'une
 *    consigne pour le fournisseur ;
 * 6. pied de document : mention du logiciel (Prévistock), référence et date de génération.
 * L'émetteur est l'entreprise cliente (fiche saisie par le responsable, CompanyProfileService) : Prévistock n'est
 * que le logiciel qui produit le document.
 * Un bon très long continue simplement sur la page suivante, avec les en-têtes de colonnes répétés.
 *
 * Police : Helvetica, l'une des polices standard que tout lecteur PDF possède (rien à embarquer), avec
 * l'encodage WinAnsi (CP1252) qui contient les lettres accentuées françaises et le symbole €.
 * Limite connue : un caractère absent de CP1252 (lettre grecque comme « Ω », idéogramme, émoji…) dans un nom
 * de produit ou de fournisseur n'est pas imprimé. Le supporter demanderait d'embarquer une police Unicode
 * (fichier TTF, encodage Identity-H), ce qui alourdit chaque PDF.
 */
@Service
@Transactional(readOnly = true)
public class PurchaseOrderPdfService {

    private static final String SOFTWARE_NAME = "Prévistock";
    private static final String NOT_PROVIDED = "non renseigné";
    private static final String ELLIPSIS = "…";

    // Couleurs de l'interface (mêmes valeurs que frontend/src/styles/_tokens.scss) : le PDF ne lit pas le SCSS,
    // elles sont donc recopiées ici une seule fois.
    private static final Color NIGHT_BLUE = new Color(0x14, 0x26, 0x3A);
    private static final Color STEEL_BLUE = new Color(0x1F, 0x4E, 0x79);
    private static final Color ORANGE = new Color(0xE0, 0x7A, 0x1F);
    private static final Color WARNING_TEXT = new Color(0x9A, 0x5B, 0x00);
    private static final Color WARNING_BACKGROUND = new Color(0xFF, 0xF4, 0xDE);
    private static final Color CARD_BACKGROUND = new Color(0xEE, 0xF3, 0xF8);
    private static final Color ZEBRA_BACKGROUND = new Color(0xF5, 0xF7, 0xFA);
    private static final Color BORDER_COLOR = new Color(0xD6, 0xDD, 0xE7);
    private static final Color TEXT_COLOR = new Color(0x1D, 0x24, 0x30);
    private static final Color MUTED_TEXT = new Color(0x6B, 0x72, 0x80);
    private static final Color BAND_MUTED_TEXT = new Color(0xB8, 0xC4, 0xD3);

    private static final BaseFont REGULAR_BASE_FONT = baseFont(false);
    private static final BaseFont BOLD_BASE_FONT = baseFont(true);

    // Nom de l'entreprise dans le bandeau : 18 points, réduits jusqu'à 11 pour un nom long, puis coupé par « … »
    private static final float COMPANY_NAME_MAX_SIZE = 18;
    private static final float COMPANY_NAME_MIN_SIZE = 11;
    private static final float BAND_SMALL_SIZE = 9;
    private static final Font BAND_SMALL_FONT = font(false, BAND_SMALL_SIZE, BAND_MUTED_TEXT);
    private static final Font REFERENCE_FONT = font(true, 15, Color.WHITE);
    private static final Font BODY_FONT = font(false, 10, TEXT_COLOR);
    private static final Font BOLD_FONT = font(true, 10, TEXT_COLOR);
    private static final Font MUTED_FONT = font(false, 8.5f, MUTED_TEXT);
    // Même taille que le texte du tableau : le numéro de ligne reste sur la même ligne de base que la désignation
    private static final Font LINE_NUMBER_FONT = font(false, 10, MUTED_TEXT);
    private static final Font TABLE_HEADER_FONT = font(true, 9.5f, Color.WHITE);
    private static final Font WARNING_LABEL_FONT = font(false, 8.5f, WARNING_TEXT);
    private static final Font WARNING_VALUE_FONT = font(true, 10, WARNING_TEXT);
    private static final Font GRAND_TOTAL_FONT = font(true, 13, NIGHT_BLUE);

    // Marges de 40 points (environ 14 mm). La première page réserve en plus la hauteur du bandeau.
    private static final float MARGIN = 40;
    private static final float BAND_HEIGHT = 64;
    private static final float ACCENT_LINE_HEIGHT = 3;
    private static final float FIRST_PAGE_TOP_MARGIN = BAND_HEIGHT + ACCENT_LINE_HEIGHT + 22;

    // Largeurs relatives des colonnes : n°, référence, désignation, quantité, prix unitaire, TVA, total.
    // La colonne TVA (« 21 % ») est prise sur la désignation, la seule qui passe à la ligne sans gêner la lecture.
    private static final float[] LINE_COLUMN_WIDTHS = {0.6f, 2f, 3.5f, 2f, 1.7f, 1.1f, 1.9f};

    private final PurchaseOrderService purchaseOrderService;
    // Émetteur du bon : nom et coordonnées de l'entreprise cliente, relus à chaque génération
    private final CompanyProfileService companyProfileService;
    private final Clock clock;

    public PurchaseOrderPdfService(PurchaseOrderService purchaseOrderService,
                                   CompanyProfileService companyProfileService, Clock clock) {
        this.purchaseOrderService = purchaseOrderService;
        this.companyProfileService = companyProfileService;
        this.clock = clock;
    }

    /**
     * Génère le PDF d'un bon validé, partiellement reçu, reçu ou soldé. Refusé (409) pour un brouillon (son contenu
     * peut encore changer) et pour un bon annulé (il ne doit pas être envoyé au fournisseur).
     */
    public PurchaseOrderPdf generate(Long orderId) {
        PurchaseOrder order = purchaseOrderService.getOrder(orderId);
        order.requireExportable();
        return new PurchaseOrderPdf(order.getReference() + ".pdf", render(order, companyProfileService.current()));
    }

    private byte[] render(PurchaseOrder order, CompanyIdentity company) {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        // try-with-resources : le document est fermé même si une erreur survient pendant sa construction.
        try (Document document = new Document(PageSize.A4, MARGIN, MARGIN, FIRST_PAGE_TOP_MARGIN, MARGIN)) {
            PdfWriter writer = PdfWriter.getInstance(document, output);
            document.open();
            // Les marges modifiées après l'ouverture ne valent qu'à partir de la page suivante :
            // une éventuelle page 2 n'a pas de bandeau, elle reprend donc des marges normales.
            document.setMargins(MARGIN, MARGIN, MARGIN, MARGIN);
            drawBand(writer.getDirectContent(), document.getPageSize(), company, order.getReference());
            document.add(keyFigures(order));
            document.add(parties(company, order.getSupplier(), order.getCreatedBy()));
            document.add(linesTable(order));
            document.add(totals(order));
            document.add(footer(order.getReference()));
        }
        // Lu APRÈS la fermeture : c'est close() qui écrit la fin du fichier PDF
        return output.toByteArray();
    }

    /**
     * Bandeau pleine largeur en haut de la première page. Il est dessiné directement sur la page (hors marges),
     * ce qu'un tableau ne permet pas ; le texte est placé à des coordonnées fixes, mesurées depuis le haut.
     */
    private void drawBand(PdfContentByte canvas, Rectangle page, CompanyIdentity company, String reference) {
        float top = page.getHeight();
        float bandBottom = top - BAND_HEIGHT;
        fillRectangle(canvas, NIGHT_BLUE, 0, bandBottom, page.getWidth(), BAND_HEIGHT);
        fillRectangle(canvas, ORANGE, 0, bandBottom - ACCENT_LINE_HEIGHT, page.getWidth(), ACCENT_LINE_HEIGHT);

        float left = MARGIN;
        float right = page.getWidth() - MARGIN;
        // Le nom de l'entreprise occupe au plus la moitié gauche : la droite est réservée à la référence du bon
        float nameMaxWidth = (right - left) / 2;
        Phrase name = fittedPhrase(company.name(), BOLD_BASE_FONT, COMPANY_NAME_MAX_SIZE, COMPANY_NAME_MIN_SIZE,
                nameMaxWidth, Color.WHITE);
        ColumnText.showTextAligned(canvas, Element.ALIGN_LEFT, name, left, top - 30, 0);
        String addressHint = bandAddressHint(company);
        if (addressHint != null) {
            ColumnText.showTextAligned(canvas, Element.ALIGN_LEFT, fittedPhrase(addressHint, REGULAR_BASE_FONT,
                    BAND_SMALL_SIZE, BAND_SMALL_SIZE, nameMaxWidth, BAND_MUTED_TEXT), left, top - 46, 0);
        }
        ColumnText.showTextAligned(canvas, Element.ALIGN_RIGHT,
                new Phrase("BON DE COMMANDE", BAND_SMALL_FONT), right, top - 25, 0);
        ColumnText.showTextAligned(canvas, Element.ALIGN_RIGHT,
                new Phrase(reference, REFERENCE_FONT), right, top - 44, 0);
    }

    /** Sous le nom, en petit : la rue, ou à défaut la localité ; rien si aucune des deux n'est renseignée. */
    private static String bandAddressHint(CompanyIdentity company) {
        return company.addressLine() != null ? company.addressLine() : company.city();
    }

    /**
     * Texte qui tient dans une largeur donnée : la police est réduite par demi-point jusqu'à sa taille minimale,
     * puis, si cela ne suffit pas, le texte est coupé et terminé par « … ». Un texte dessiné à des coordonnées fixes
     * (bandeau) ne passe pas à la ligne : sans cela, un nom long déborderait sur la référence du bon.
     * Les retours à la ligne éventuels sont remplacés par des espaces (une seule ligne disponible).
     */
    private static Phrase fittedPhrase(String text, BaseFont baseFont, float maxSize, float minSize, float maxWidth,
                                       Color color) {
        String oneLine = text.replaceAll("[\\s\\p{Cc}\\p{Zl}\\p{Zp}]+", " ").strip();
        float size = maxSize;
        while (size > minSize && baseFont.getWidthPoint(oneLine, size) > maxWidth) {
            size = Math.max(minSize, size - 0.5f);
        }
        String fitted = oneLine;
        if (baseFont.getWidthPoint(fitted, size) > maxWidth) {
            // Coupé caractère par caractère (en caractères Unicode, jamais au milieu d'un caractère)
            int[] codePoints = oneLine.codePoints().toArray();
            int length = codePoints.length;
            do {
                length--;
                fitted = new String(codePoints, 0, length).strip() + ELLIPSIS;
            } while (length > 0 && baseFont.getWidthPoint(fitted, size) > maxWidth);
        }
        return new Phrase(fitted, new Font(baseFont, size, Font.NORMAL, color));
    }

    private static void fillRectangle(PdfContentByte canvas, Color color, float x, float y, float width, float height) {
        canvas.saveState();
        canvas.setColorFill(color);
        canvas.rectangle(x, y, width, height);
        canvas.fill();
        canvas.restoreState();
    }

    /** Trois chiffres clés côte à côte ; la livraison prévue, la date qui engage le fournisseur, ressort en ambre. */
    private PdfPTable keyFigures(PurchaseOrder order) {
        LocalDate validationDate = LocalDate.ofInstant(order.getValidatedAt(), clock.getZone());
        PdfPTable figures = new PdfPTable(3);
        figures.setWidthPercentage(100);
        figures.setSpacingAfter(12);
        figures.addCell(keyFigureCell("Validé le", date(validationDate), MUTED_FONT, BODY_FONT, null));
        figures.addCell(keyFigureCell("Livraison prévue", date(order.getExpectedDeliveryDate()),
                WARNING_LABEL_FONT, WARNING_VALUE_FONT, WARNING_BACKGROUND));
        // Même délai que l'écran de détail : celui qui a fixé la livraison prévue à la validation
        figures.addCell(keyFigureCell("Délai de livraison",
                quantity(order.leadTimeDays(clock.getZone()), "jour"), MUTED_FONT, BODY_FONT, null));
        return figures;
    }

    private PdfPCell keyFigureCell(String label, String value, Font labelFont, Font valueFont, Color background) {
        Paragraph content = new Paragraph();
        content.add(new Phrase(label + "\n", labelFont));
        content.add(new Phrase(value, valueFont));
        PdfPCell cell = new PdfPCell(content);
        cell.setBorderColor(BORDER_COLOR);
        cell.setBorderWidth(0.5f);
        cell.setPadding(6);
        cell.setLeading(0, 1.3f);
        if (background != null) {
            cell.setBackgroundColor(background);
        }
        return cell;
    }

    /**
     * Deux cartes côte à côte, séparées par une colonne vide : l'entreprise émettrice à gauche (liseré bleu), le
     * fournisseur destinataire à droite (liseré orange).
     */
    private PdfPTable parties(CompanyIdentity company, Supplier supplier, User author) {
        PdfPTable parties = new PdfPTable(new float[] {1, 0.06f, 1});
        parties.setWidthPercentage(100);
        parties.setSpacingAfter(14);
        String authorName = author == null ? NOT_PROVIDED : author.getFullName();
        parties.addCell(partyCard("Émetteur", company.name(), issuerDetails(company), "Établi par " + authorName,
                STEEL_BLUE));
        parties.addCell(emptyCell());
        parties.addCell(partyCard("Fournisseur", supplier.getName(),
                List.of(orNotProvided(supplier.getEmail()), orNotProvided(supplier.getPhone())), null, ORANGE));
        return parties;
    }

    /**
     * Coordonnées de l'entreprise, seulement celles qui sont renseignées : adresse, TVA, e-mail, téléphone.
     * Contrairement au fournisseur, rien n'est marqué « non renseigné » : le fournisseur n'a pas à voir les
     * lacunes de la fiche de son client.
     */
    private static List<String> issuerDetails(CompanyIdentity company) {
        List<String> details = new ArrayList<>(company.addressLines());
        if (company.vatNumber() != null) {
            details.add("TVA : " + company.vatNumber());
        }
        if (company.email() != null) {
            details.add(company.email());
        }
        if (company.phone() != null) {
            details.add(company.phone());
        }
        return details;
    }

    /** Carte : intitulé, nom en gras, une ligne par détail, puis une note discrète facultative. */
    private PdfPCell partyCard(String heading, String name, List<String> details, String note, Color accent) {
        Paragraph content = new Paragraph();
        content.add(new Phrase(heading + "\n", MUTED_FONT));
        content.add(new Phrase(name, BOLD_FONT));
        for (String detail : details) {
            content.add(new Phrase("\n" + detail, BODY_FONT));
        }
        if (note != null) {
            content.add(new Phrase("\n" + note, MUTED_FONT));
        }
        PdfPCell cell = new PdfPCell(content);
        cell.setBackgroundColor(CARD_BACKGROUND);
        // Seule la bordure gauche est visible : un liseré épais de la couleur de la carte
        cell.setUseVariableBorders(true);
        cell.setBorder(Rectangle.LEFT);
        cell.setBorderWidthLeft(3);
        cell.setBorderColorLeft(accent);
        cell.setPadding(8);
        // Interligne de 1,3 × la taille du texte : les lignes du bloc ne se touchent pas
        cell.setLeading(0, 1.3f);
        return cell;
    }

    /** Tableau des lignes triées par désignation et numérotées ; une ligne sur deux est grisée. */
    private PdfPTable linesTable(PurchaseOrder order) {
        PdfPTable table = new PdfPTable(LINE_COLUMN_WIDTHS);
        table.setWidthPercentage(100);
        table.setSpacingAfter(12);
        // En-têtes répétés si le tableau continue sur la page suivante
        table.setHeaderRows(1);
        // En-têtes alignés comme leur colonne : textes à gauche, nombres à droite
        table.addCell(headerCell("#", Element.ALIGN_LEFT));
        table.addCell(headerCell("Réf.", Element.ALIGN_LEFT));
        table.addCell(headerCell("Désignation", Element.ALIGN_LEFT));
        table.addCell(headerCell("Quantité", Element.ALIGN_RIGHT));
        table.addCell(headerCell("PU HTVA", Element.ALIGN_RIGHT));
        table.addCell(headerCell("TVA", Element.ALIGN_RIGHT));
        table.addCell(headerCell("Total HTVA", Element.ALIGN_RIGHT));
        int number = 1;
        for (PurchaseOrderLine line : order.getLines().stream().sorted(PurchaseOrderLine.BY_PRODUCT_NAME).toList()) {
            addLineRow(table, number, line);
            number++;
        }
        return table;
    }

    private void addLineRow(PdfPTable table, int number, PurchaseOrderLine line) {
        Product product = line.getProduct();
        // Une ligne sur deux grisée (1re, 3e…) : l'œil suit plus facilement une ligne d'un bout à l'autre
        Color background = number % 2 == 1 ? ZEBRA_BACKGROUND : null;
        table.addCell(bodyCell(new Phrase(String.valueOf(number), LINE_NUMBER_FONT), Element.ALIGN_LEFT, background));
        table.addCell(bodyCell(new Phrase(product.getSku(), BODY_FONT), Element.ALIGN_LEFT, background));
        table.addCell(bodyCell(new Phrase(product.getName(), BODY_FONT), Element.ALIGN_LEFT, background));
        table.addCell(bodyCell(quantityWithPacks(line.getQuantityOrdered(), product), Element.ALIGN_RIGHT, background));
        table.addCell(bodyCell(new Phrase(amount(line.getUnitPrice()), BODY_FONT), Element.ALIGN_RIGHT, background));
        table.addCell(bodyCell(new Phrase(line.getVatRate().label(), BODY_FONT), Element.ALIGN_RIGHT, background));
        table.addCell(bodyCell(new Phrase(amount(line.getLineTotal()), BODY_FONT), Element.ALIGN_RIGHT, background));
    }

    /**
     * « 15 pièces », et dessous « 3 lots de 5 » quand le produit se vend par lots : le fournisseur prépare des
     * lots, pas des pièces. Rien sous la quantité si elle n'est pas un multiple du lot (quantité modifiée à la main).
     */
    private static Phrase quantityWithPacks(int quantityOrdered, Product product) {
        Phrase phrase = new Phrase(quantity(quantityOrdered, product.getUnit()), BODY_FONT);
        int packSize = product.getPackSize();
        if (packSize > 1 && quantityOrdered % packSize == 0) {
            phrase.add(new Chunk("\n" + quantity(quantityOrdered / packSize, "lot") + " de " + packSize, MUTED_FONT));
        }
        return phrase;
    }

    /** Consigne au fournisseur à gauche ; à droite, total HTVA, une ligne de TVA par taux présent, puis total TVAC. */
    private PdfPTable totals(PurchaseOrder order) {
        IndicativeVat vat = IndicativeVat.of(order.getLines());
        PdfPTable layout = new PdfPTable(new float[] {1.15f, 1});
        layout.setWidthPercentage(100);
        layout.setSpacingAfter(18);
        PdfPCell note = new PdfPCell(new Phrase("Merci d'indiquer la référence " + order.getReference()
                + " sur le bon de livraison. TVA indicative : le montant dû est celui de votre facture.", MUTED_FONT));
        note.setBorder(Rectangle.NO_BORDER);
        note.setVerticalAlignment(Element.ALIGN_BOTTOM);
        note.setPaddingRight(16);
        note.setLeading(0, 1.3f);
        layout.addCell(note);

        PdfPTable amounts = new PdfPTable(2);
        amounts.addCell(amountLabel("Total HTVA", false));
        amounts.addCell(amountValue(amount(vat.excludingVat()), BODY_FONT, false));
        List<IndicativeVat.RateSubtotal> subtotals = vat.subtotals();
        for (int index = 0; index < subtotals.size(); index++) {
            IndicativeVat.RateSubtotal subtotal = subtotals.get(index);
            // Seule la dernière ligne de TVA est soulignée : le filet sépare le détail du total à payer
            boolean last = index == subtotals.size() - 1;
            amounts.addCell(amountLabel("TVA " + subtotal.rate().label(), last));
            amounts.addCell(amountValue(amount(subtotal.vat()), BODY_FONT, last));
        }
        // Espace avant le total à payer, mis en avant dans un cadre orange
        PdfPCell spacer = emptyCell();
        spacer.setColspan(2);
        spacer.setFixedHeight(6);
        amounts.addCell(spacer);
        amounts.addCell(grandTotal(amount(vat.includingVat())));
        PdfPCell amountsCell = new PdfPCell(amounts);
        amountsCell.setBorder(Rectangle.NO_BORDER);
        layout.addCell(amountsCell);
        return layout;
    }

    private PdfPCell amountLabel(String text, boolean underlined) {
        return amountCell(new Phrase(text, MUTED_FONT), Element.ALIGN_LEFT, underlined);
    }

    private PdfPCell amountValue(String text, Font font, boolean underlined) {
        return amountCell(new Phrase(text, font), Element.ALIGN_RIGHT, underlined);
    }

    private PdfPCell amountCell(Phrase phrase, int alignment, boolean underlined) {
        PdfPCell cell = new PdfPCell(phrase);
        cell.setHorizontalAlignment(alignment);
        cell.setBorder(underlined ? Rectangle.BOTTOM : Rectangle.NO_BORDER);
        cell.setBorderColor(BORDER_COLOR);
        cell.setBorderWidth(0.5f);
        cell.setPaddingTop(3);
        cell.setPaddingBottom(5);
        return cell;
    }

    /**
     * Total à payer dans un cadre orange d'un seul tenant : une cellule bordée (sur les deux colonnes) qui contient
     * un petit tableau sans bordure, libellé à gauche et montant à droite.
     */
    private PdfPCell grandTotal(String amountText) {
        PdfPTable inner = new PdfPTable(2);
        inner.addCell(grandTotalPart(new Phrase("Total TVAC", BOLD_FONT), Element.ALIGN_LEFT));
        inner.addCell(grandTotalPart(new Phrase(amountText, GRAND_TOTAL_FONT), Element.ALIGN_RIGHT));
        PdfPCell frame = new PdfPCell(inner);
        frame.setColspan(2);
        frame.setBorderColor(ORANGE);
        frame.setBorderWidth(1.5f);
        frame.setPadding(5);
        return frame;
    }

    private static PdfPCell grandTotalPart(Phrase phrase, int alignment) {
        PdfPCell cell = new PdfPCell(phrase);
        cell.setHorizontalAlignment(alignment);
        cell.setVerticalAlignment(Element.ALIGN_MIDDLE);
        cell.setBorder(Rectangle.NO_BORDER);
        cell.setPadding(2);
        return cell;
    }

    /** Pied du document : un filet puis le logiciel qui a produit le document, la référence et la date. */
    private PdfPTable footer(String reference) {
        PdfPTable footer = new PdfPTable(1);
        footer.setWidthPercentage(100);
        PdfPCell cell = new PdfPCell(new Phrase("Généré avec " + SOFTWARE_NAME + " · " + reference
                + " · le " + date(LocalDate.now(clock)), MUTED_FONT));
        cell.setBorder(Rectangle.TOP);
        cell.setBorderColor(BORDER_COLOR);
        cell.setBorderWidth(0.5f);
        cell.setPaddingTop(6);
        footer.addCell(cell);
        return footer;
    }

    private PdfPCell headerCell(String text, int alignment) {
        PdfPCell cell = new PdfPCell(new Phrase(text, TABLE_HEADER_FONT));
        cell.setHorizontalAlignment(alignment);
        cell.setBackgroundColor(STEEL_BLUE);
        cell.setBorder(Rectangle.NO_BORDER);
        cell.setPadding(5);
        return cell;
    }

    private PdfPCell bodyCell(Phrase phrase, int alignment, Color background) {
        PdfPCell cell = new PdfPCell(phrase);
        cell.setHorizontalAlignment(alignment);
        cell.setBorder(Rectangle.BOTTOM);
        cell.setBorderColor(BORDER_COLOR);
        cell.setBorderWidth(0.5f);
        cell.setPadding(5);
        cell.setPaddingBottom(6);
        cell.setLeading(0, 1.25f);
        if (background != null) {
            cell.setBackgroundColor(background);
        }
        return cell;
    }

    private static PdfPCell emptyCell() {
        PdfPCell cell = new PdfPCell();
        cell.setBorder(Rectangle.NO_BORDER);
        return cell;
    }

    private static String orNotProvided(String value) {
        return value == null ? NOT_PROVIDED : value;
    }

    /**
     * Helvetica en encodage CP1252 (WinAnsi) : accents, « · » et € s'affichent correctement.
     * NOT_EMBEDDED : police standard du PDF, déjà présente dans tous les lecteurs.
     */
    private static Font font(boolean bold, float size, Color color) {
        return new Font(baseFont(bold), size, Font.NORMAL, color);
    }

    private static BaseFont baseFont(boolean bold) {
        try {
            return BaseFont.createFont(bold ? BaseFont.HELVETICA_BOLD : BaseFont.HELVETICA,
                    BaseFont.CP1252, BaseFont.NOT_EMBEDDED);
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }
}
