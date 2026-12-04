package be.makerhub.notification;

import static be.makerhub.notification.NotificationTestData.TODAY;
import static be.makerhub.notification.NotificationTestData.forecast;
import static be.makerhub.notification.NotificationTestData.order;
import static be.makerhub.notification.NotificationTestData.product;
import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.List;

import org.junit.jupiter.api.Test;

import be.makerhub.forecast.ForecastStatus;
import be.makerhub.order.PurchaseOrderStatus;
import be.makerhub.order.dto.PurchaseOrderDetail;

/**
 * Textes des notifications : format français des dates et des montants, guillemets, singulier / pluriel du délai,
 * textes du circuit d'approbation (nom inconnu, longueur bornée par la colonne de 300 caractères).
 */
class NotificationMessagesTest {

    @Test
    void thresholdReached_mentionsStockUnitAndThreshold() {
        assertThat(NotificationMessages.thresholdReached(
                product(1L, "Filament PLA blanc 1,75 mm (1 kg)", "bobine", 5, 5, 4)))
                .isEqualTo("Seuil minimum atteint pour « Filament PLA blanc 1,75 mm (1 kg) » : stock 5 bobine (seuil 5).");
    }

    @Test
    void stockoutForecast_critical_mentionsFrenchDateAndLeadTime() {
        assertThat(NotificationMessages.stockoutForecast(forecast(
                product(1L, "Carte de développement ESP32", "pièce", 4, 10, 10),
                ForecastStatus.CRITICAL, TODAY.plusDays(8))))
                .isEqualTo("Rupture prévue le 18/11/2026 pour « Carte de développement ESP32 », avant la livraison "
                        + "la plus rapide possible (délai du fournisseur : 10 jours).");
    }

    @Test
    void stockoutForecast_outOfStock_saysOutOfStockWithSingularDay() {
        assertThat(NotificationMessages.stockoutForecast(forecast(
                product(1L, "Filament TPU flexible rouge", "bobine", 0, 2, 1), ForecastStatus.OUT_OF_STOCK, TODAY)))
                .isEqualTo("« Filament TPU flexible rouge » est en rupture de stock (délai du fournisseur : 1 jour).");
    }

    @Test
    void lateDelivery_mentionsReferenceSupplierAndExpectedDate() {
        assertThat(NotificationMessages.lateDelivery(order(7L, "BC-2026-0001", TODAY.minusDays(2), true)))
                .isEqualTo("Livraison en retard : le bon BC-2026-0001 de ElectroComposants était attendu le 08/11/2026.");
    }

    // ---------- Circuit d'approbation ----------

    /** Montant au format français : espace insécable avant « € » (FrenchFormat.amount). */
    @Test
    void approvalRequested_mentionsReferenceSupplierAmountAndSubmitter() {
        assertThat(NotificationMessages.approvalRequested(detail("Marc Magasinier", null, null, "569.00")))
                .isEqualTo("Bon BC-2026-0412 de Matériaux Laser Wallonie à approuver (569,00 €), "
                        + "soumis par Marc Magasinier.");
    }

    @Test
    void orderApproved_mentionsTheApprover() {
        assertThat(NotificationMessages.orderApproved(detail("Marc Magasinier", "Rita Responsable", null, "569.00")))
                .isEqualTo("Bon BC-2026-0412 de Matériaux Laser Wallonie approuvé par Rita Responsable : "
                        + "il peut être envoyé au fournisseur.");
    }

    /** Le motif n'est pas recopié : le bon reste la seule source de vérité. */
    @Test
    void orderRejected_mentionsTheRejecterButNotTheReason() {
        assertThat(NotificationMessages.orderRejected(detail("Marc Magasinier", null, "Rita Responsable", "569.00")))
                .isEqualTo("Bon BC-2026-0412 de Matériaux Laser Wallonie refusé par Rita Responsable : "
                        + "motif à consulter dans le bon.")
                .doesNotContain("Trop de panneaux");
    }

    /** Compte supprimé depuis (nom null) : la phrase reste correcte. */
    @Test
    void approvalMessages_withUnknownNames_sayAUser() {
        PurchaseOrderDetail anonymous = detail(null, null, null, "569.00");

        assertThat(NotificationMessages.approvalRequested(anonymous)).endsWith("soumis par un utilisateur.");
        assertThat(NotificationMessages.orderApproved(anonymous)).contains("approuvé par un utilisateur :");
        assertThat(NotificationMessages.orderRejected(anonymous)).contains("refusé par un utilisateur :");
    }

    /** Cas extrêmes : référence de 20, fournisseur et noms de 100, montant à 13 chiffres → 300 caractères au plus. */
    @Test
    void approvalMessages_withLongestValues_fitInTheColumn() {
        String longName = "N".repeat(100);
        PurchaseOrderDetail longest = new PurchaseOrderDetail(1L, "BC-2026-123456789012", 1L, "F".repeat(100),
                PurchaseOrderStatus.PENDING_APPROVAL, NotificationTestData.NOW, null, null, false, 1,
                new BigDecimal("99999999999.99"), NotificationTestData.NOW, longName, null, 1, longName, longName,
                null, longName, null, true, new BigDecimal("500.00"), List.of());

        assertThat(List.of(NotificationMessages.approvalRequested(longest), NotificationMessages.orderApproved(longest),
                NotificationMessages.orderRejected(longest)))
                .allSatisfy(message -> assertThat(message).hasSizeLessThanOrEqualTo(300));
    }

    /** Bon n° 412 de Matériaux Laser Wallonie avec les noms donnés (null = jamais fait ou compte supprimé). */
    private static PurchaseOrderDetail detail(String submittedBy, String validatedBy, String rejectedBy, String total) {
        return new PurchaseOrderDetail(412L, "BC-2026-0412", 5L, "Matériaux Laser Wallonie",
                PurchaseOrderStatus.PENDING_APPROVAL, NotificationTestData.NOW, null, null, false, 2,
                new BigDecimal(total), NotificationTestData.NOW, "Marc Magasinier", null, 5, submittedBy, validatedBy,
                null, rejectedBy, rejectedBy == null ? null : "Trop de panneaux", true, new BigDecimal("500.00"),
                List.of());
    }
}
