package be.makerhub.settings;

import java.math.BigDecimal;

/**
 * Paramètres de gestion d'origine (migration V9), pour les tests unitaires qui simulent AppSettingsService.
 */
public final class SettingsTestData {

    /** Seuil 500,00 €, marge 7 j, couverture 14 j, coefficient 1,50 : mêmes valeurs que la base de test. */
    public static final ManagementSettings DEFAULT_SETTINGS =
            new ManagementSettings(new BigDecimal("500.00"), 7, 14, new BigDecimal("1.50"));

    private SettingsTestData() {
    }

    /** Paramètres d'origine avec un autre seuil d'approbation. */
    public static ManagementSettings withApprovalThreshold(String threshold) {
        return new ManagementSettings(new BigDecimal(threshold), DEFAULT_SETTINGS.orderMarginDays(),
                DEFAULT_SETTINGS.coverageDays(), DEFAULT_SETTINGS.unusualConsumptionRatio());
    }
}
