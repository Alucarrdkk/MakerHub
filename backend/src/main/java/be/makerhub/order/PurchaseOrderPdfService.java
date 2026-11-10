package be.makerhub.order;

import static be.makerhub.common.FrenchFormat.amount;
import static be.makerhub.common.FrenchFormat.date;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Clock;
import java.time.LocalDate;

import org.openpdf.text.Document;
import org.openpdf.text.Element;
import org.openpdf.text.Font;
import org.openpdf.text.PageSize;
import org.openpdf.text.Paragraph;
import org.openpdf.text.Phrase;
import org.openpdf.text.Rectangle;
import org.openpdf.text.pdf.BaseFont;
import org.openpdf.text.pdf.PdfPCell;
import org.openpdf.text.pdf.PdfPTable;
import org.openpdf.text.pdf.PdfWriter;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import be.makerhub.supplier.Supplier;
import be.makerhub.user.User;

/**
 * Export d'un bon de commande en PDF (bibliothèque OpenPDF), le document envoyé au fournisseur.
 *
 * Police : Helvetica, l'une des polices standard que tout lecteur PDF possède (rien à embarquer), avec
 * l'encodage WinAnsi (CP1252) qui contient les lettres accentuées françaises et le symbole €.
 * Limite connue : un caractère absent de CP1252 (lettre grecque comme « Ω », idéogramme, émoji…) dans un nom
 * de produit ou de fournisseur n'est pas imprimé. Le supporter demanderait d'embarquer une police Unicode
 * (fichier TTF, encodage Identity-H), ce qui alourdit chaque PDF.
 * Mise en page A4 sobre : en-tête, blocs émetteur / fournisseur, tableau des lignes, total, auteur.
 */
@Service
@Transactional(readOnly = true)
public class PurchaseOrderPdfService {

    private static final String ISSUER_NAME = "MakerHub";
    private static final String ISSUER_DESCRIPTION = "Atelier de fabrication — service magasin";
    private static final String NOT_PROVIDED = "non renseigné";

    private static final Color HEADER_BACKGROUND = new Color(230, 233, 240);
    private static final Color BORDER_COLOR = new Color(190, 195, 205);
    private static final Color MUTED_TEXT = new Color(90, 90, 90);

    // Largeurs relatives des colonnes : référence, désignation, quantité, prix unitaire, total
    private static final float[] LINE_COLUMN_WIDTHS = {2.2f, 5f, 1.8f, 1.8f, 1.8f};

    private static final Font TITLE_FONT = font(true, 20, Color.BLACK);
    private static final Font HEADING_FONT = font(true, 11, Color.BLACK);
    private static final Font BODY_FONT = font(false, 10, Color.BLACK);
    private static final Font BOLD_FONT = font(true, 10, Color.BLACK);
    private static final Font MUTED_FONT = font(false, 9, MUTED_TEXT);

    private final PurchaseOrderService purchaseOrderService;
    private final Clock clock;

    public PurchaseOrderPdfService(PurchaseOrderService purchaseOrderService, Clock clock) {
        this.purchaseOrderService = purchaseOrderService;
        this.clock = clock;
    }

    /**
     * Génère le PDF d'un bon validé, partiellement reçu, reçu ou soldé. Refusé (409) pour un brouillon (son contenu
     * peut encore changer) et pour un bon annulé (il ne doit pas être envoyé au fournisseur).
     */
    public PurchaseOrderPdf generate(Long orderId) {
        PurchaseOrder order = purchaseOrderService.getOrder(orderId);
        order.requireExportable();
        return new PurchaseOrderPdf(order.getReference() + ".pdf", render(order));
    }

    private byte[] render(PurchaseOrder order) {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        // try-with-resources : le document est fermé même si une erreur survient pendant sa construction.
        // Marges de 40 points (environ 14 mm) sur les quatre côtés.
        try (Document document = new Document(PageSize.A4, 40, 40, 40, 40)) {
            PdfWriter.getInstance(document, output);
            document.open();
            document.add(title(order));
            document.add(datesBlock(order));
            document.add(partiesBlock(order.getSupplier()));
            document.add(linesTable(order));
            document.add(authorBlock(order.getCreatedBy()));
        }
        // Lu APRÈS la fermeture : c'est close() qui écrit la fin du fichier PDF
        return output.toByteArray();
    }

    private Paragraph title(PurchaseOrder order) {
        Paragraph title = new Paragraph("Bon de commande " + order.getReference(), TITLE_FONT);
        title.setSpacingAfter(6);
        return title;
    }

    private Paragraph datesBlock(PurchaseOrder order) {
        LocalDate validationDate = LocalDate.ofInstant(order.getValidatedAt(), clock.getZone());
        Paragraph dates = new Paragraph();
        dates.add(new Phrase("Date de validation : " + date(validationDate) + "\n", BODY_FONT));
        dates.add(new Phrase("Livraison prévue : " + date(order.getExpectedDeliveryDate()), BODY_FONT));
        dates.setSpacingAfter(16);
        return dates;
    }

    /** Deux blocs côte à côte : l'émetteur (l'atelier) à gauche, le fournisseur destinataire à droite. */
    private PdfPTable partiesBlock(Supplier supplier) {
        PdfPTable parties = new PdfPTable(2);
        parties.setWidthPercentage(100);
        parties.setSpacingAfter(18);
        parties.addCell(partyCell("Émetteur", ISSUER_NAME, ISSUER_DESCRIPTION));
        parties.addCell(partyCell("Fournisseur", supplier.getName(),
                "E-mail : " + orNotProvided(supplier.getEmail()) + "\n"
                        + "Téléphone : " + orNotProvided(supplier.getPhone())));
        return parties;
    }

    private PdfPCell partyCell(String heading, String name, String details) {
        Paragraph content = new Paragraph();
        content.add(new Phrase(heading.toUpperCase() + "\n", MUTED_FONT));
        content.add(new Phrase(name + "\n", HEADING_FONT));
        content.add(new Phrase(details, BODY_FONT));
        PdfPCell cell = new PdfPCell(content);
        cell.setBorderColor(BORDER_COLOR);
        cell.setPadding(8);
        // Interligne de 1,3 × la taille du texte : les lignes du bloc ne se touchent pas
        cell.setLeading(0, 1.3f);
        return cell;
    }

    /** Tableau des lignes triées par désignation, avec une ligne de total général. */
    private PdfPTable linesTable(PurchaseOrder order) {
        PdfPTable table = new PdfPTable(LINE_COLUMN_WIDTHS);
        table.setWidthPercentage(100);
        table.setHeaderRows(1);
        // En-têtes alignés comme leur colonne : textes à gauche, nombres à droite
        table.addCell(headerCell("Référence", Element.ALIGN_LEFT));
        table.addCell(headerCell("Désignation", Element.ALIGN_LEFT));
        table.addCell(headerCell("Quantité", Element.ALIGN_RIGHT));
        table.addCell(headerCell("Prix unitaire", Element.ALIGN_RIGHT));
        table.addCell(headerCell("Total", Element.ALIGN_RIGHT));
        order.getLines().stream()
                .sorted(PurchaseOrderLine.BY_PRODUCT_NAME)
                .forEach(line -> addLineRow(table, line));
        addTotalRow(table, order);
        return table;
    }

    private void addLineRow(PdfPTable table, PurchaseOrderLine line) {
        table.addCell(bodyCell(line.getProduct().getSku(), Element.ALIGN_LEFT, BODY_FONT));
        table.addCell(bodyCell(line.getProduct().getName(), Element.ALIGN_LEFT, BODY_FONT));
        table.addCell(bodyCell(line.getQuantityOrdered() + " " + line.getProduct().getUnit(), Element.ALIGN_RIGHT, BODY_FONT));
        table.addCell(bodyCell(amount(line.getUnitPrice()), Element.ALIGN_RIGHT, BODY_FONT));
        table.addCell(bodyCell(amount(line.getLineTotal()), Element.ALIGN_RIGHT, BODY_FONT));
    }

    private void addTotalRow(PdfPTable table, PurchaseOrder order) {
        PdfPCell label = bodyCell("Total général", Element.ALIGN_RIGHT, BOLD_FONT);
        // Le libellé occupe les quatre premières colonnes, le montant la dernière
        label.setColspan(4);
        table.addCell(label);
        table.addCell(bodyCell(amount(order.getTotalAmount()), Element.ALIGN_RIGHT, BOLD_FONT));
    }

    private Paragraph authorBlock(User author) {
        String name = author == null ? NOT_PROVIDED : author.getFullName();
        Paragraph paragraph = new Paragraph("Bon établi par : " + name, MUTED_FONT);
        paragraph.setSpacingBefore(24);
        return paragraph;
    }

    private PdfPCell headerCell(String text, int alignment) {
        PdfPCell cell = bodyCell(text, alignment, BOLD_FONT);
        cell.setBackgroundColor(HEADER_BACKGROUND);
        return cell;
    }

    private PdfPCell bodyCell(String text, int alignment, Font font) {
        PdfPCell cell = new PdfPCell(new Phrase(text, font));
        cell.setHorizontalAlignment(alignment);
        cell.setBorder(Rectangle.BOTTOM);
        cell.setBorderColor(BORDER_COLOR);
        cell.setPaddingTop(5);
        cell.setPaddingBottom(6);
        return cell;
    }

    private static String orNotProvided(String value) {
        return value == null ? NOT_PROVIDED : value;
    }

    /**
     * Helvetica en encodage CP1252 (WinAnsi) : accents et € s'affichent correctement.
     * NOT_EMBEDDED : police standard du PDF, déjà présente dans tous les lecteurs.
     */
    private static Font font(boolean bold, float size, Color color) {
        try {
            BaseFont baseFont = BaseFont.createFont(bold ? BaseFont.HELVETICA_BOLD : BaseFont.HELVETICA,
                    BaseFont.CP1252, BaseFont.NOT_EMBEDDED);
            return new Font(baseFont, size, Font.NORMAL, color);
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }
}
