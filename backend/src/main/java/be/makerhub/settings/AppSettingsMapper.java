package be.makerhub.settings;

import be.makerhub.settings.dto.AppSettingsRequest;
import be.makerhub.settings.dto.AppSettingsResponse;

/**
 * Conversion entité ↔ DTO, écrite à la main pour rester simple à lire.
 * La réponse lit l'auteur de la dernière modification : à appeler dans une transaction.
 */
public final class AppSettingsMapper {

    private AppSettingsMapper() {
    }

    public static AppSettingsResponse toResponse(AppSettings settings) {
        return new AppSettingsResponse(
                settings.getApprovalThreshold(),
                settings.getOrderMarginDays(),
                settings.getCoverageDays(),
                settings.getUnusualConsumptionRatio(),
                settings.getUpdatedAt(),
                settings.getUpdatedBy() == null ? null : settings.getUpdatedBy().getFullName());
    }

    /** Requête déjà validée (@Valid) : aucun champ n'est null. */
    public static ManagementSettings toValues(AppSettingsRequest request) {
        return new ManagementSettings(
                request.approvalThreshold(),
                request.orderMarginDays(),
                request.coverageDays(),
                request.unusualConsumptionRatio());
    }
}
