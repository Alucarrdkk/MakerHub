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

    /**
     * @param aiProviderId fournisseur d'IA effectif, calculé par AppSettingsService : il dépend aussi des clés API
     *                     du serveur, pas seulement de la colonne ai_provider
     * @param unavailableAiChoiceId choix du responsable resté sans clé API (remplacé par aiProviderId), ou null
     */
    public static AppSettingsResponse toResponse(AppSettings settings, String aiProviderId,
                                                 String unavailableAiChoiceId) {
        return new AppSettingsResponse(
                settings.getApprovalThreshold(),
                settings.getOrderMarginDays(),
                settings.getCoverageDays(),
                settings.getUnusualConsumptionRatio(),
                aiProviderId,
                unavailableAiChoiceId,
                settings.getUpdatedAt(),
                settings.getUpdatedBy() == null ? null : settings.getUpdatedBy().getFullName());
    }

    /** Requête déjà validée (@Valid) : aucun champ n'est null. Le fournisseur d'IA est validé à part (service). */
    public static ManagementSettings toValues(AppSettingsRequest request) {
        return new ManagementSettings(
                request.approvalThreshold(),
                request.orderMarginDays(),
                request.coverageDays(),
                request.unusualConsumptionRatio());
    }
}
