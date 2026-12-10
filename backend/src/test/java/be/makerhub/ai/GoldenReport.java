package be.makerhub.ai;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;

/**
 * Rapport d'une campagne d'évaluation, en Markdown (backend/target/golden-report.md) : score global et par
 * catégorie, coût total, puis un tableau des cas et le détail des échecs (réponse complète, pour décider si c'est
 * l'assistant qui se trompe ou l'attente qui est trop stricte).
 */
final class GoldenReport {

    private GoldenReport() {
    }

    /** Part des cas réussis, entre 0 et 1. */
    static double score(List<GoldenResult> results) {
        return results.isEmpty() ? 0 : (double) results.stream().filter(GoldenResult::passed).count() / results.size();
    }

    static String toMarkdown(List<GoldenResult> results, String provider, String model) {
        StringBuilder report = new StringBuilder();
        long passed = results.stream().filter(GoldenResult::passed).count();
        report.append("# Évaluation de l'assistant sur le jeu de référence\n\n")
                .append("- Date : ").append(LocalDateTime.now().format(DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm")))
                .append("\n- Fournisseur : ").append(provider).append(" — modèle : ").append(model)
                .append("\n- **Score : ").append(passed).append(" / ").append(results.size()).append(" (")
                .append(percent(score(results))).append(")**")
                .append("\n- Jetons : ").append(sum(results, GoldenResult::inputTokens)).append(" en entrée, ")
                .append(sum(results, GoldenResult::outputTokens)).append(" en sortie")
                .append("\n- Coût estimé : ").append(totalCost(results)).append(" $").append(unknownCostNote(results))
                .append("\n\n");

        report.append("## Par catégorie\n\n| Catégorie | Réussis |\n|---|---|\n");
        byCategory(results).forEach((category, group) -> report.append("| ").append(category).append(" | ")
                .append(group.stream().filter(GoldenResult::passed).count()).append(" / ").append(group.size())
                .append(" |\n"));

        report.append("\n## Cas\n\n| Cas | Verdict | Outils appelés | Jetons | Durée | Critères ratés |\n")
                .append("|---|---|---|---|---|---|\n");
        for (GoldenResult result : results) {
            report.append("| ").append(result.golden().id())
                    .append(" | ").append(result.passed() ? "réussi" : "**échec**")
                    .append(" | ").append(String.join(", ", result.sources()))
                    .append(" | ").append(Objects.requireNonNullElse(result.inputTokens(), 0)).append(" + ")
                    .append(Objects.requireNonNullElse(result.outputTokens(), 0))
                    .append(" | ").append(result.durationMs() / 1000).append(" s")
                    .append(" | ").append(cell(String.join(" ; ", result.failures()))).append(" |\n");
        }

        List<GoldenResult> failed = results.stream().filter(result -> !result.passed()).toList();
        if (!failed.isEmpty()) {
            report.append("\n## Détail des échecs\n");
            for (GoldenResult result : failed) {
                report.append("\n### ").append(result.golden().id()).append("\n\n")
                        .append("**Question** : ").append(result.golden().question()).append("\n\n")
                        .append("**Critères ratés** : ").append(String.join(" ; ", result.failures())).append("\n\n")
                        .append("**Réponse** :\n\n> ").append(result.reply().replace("\n", "\n> ")).append("\n");
            }
        }
        return report.toString();
    }

    private static Map<String, List<GoldenResult>> byCategory(List<GoldenResult> results) {
        Map<String, List<GoldenResult>> groups = new LinkedHashMap<>();
        results.forEach(result -> groups.computeIfAbsent(result.golden().category(), key -> new ArrayList<>())
                .add(result));
        return groups;
    }

    private static long sum(List<GoldenResult> results, Function<GoldenResult, Integer> tokens) {
        return results.stream().map(tokens).filter(Objects::nonNull).mapToLong(Integer::longValue).sum();
    }

    private static BigDecimal totalCost(List<GoldenResult> results) {
        return results.stream().map(GoldenResult::estimatedCostUsd).filter(Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    /** Un modèle absent de app.ai.pricing n'a pas de coût : le total serait sous-estimé sans le dire. */
    private static String unknownCostNote(List<GoldenResult> results) {
        long unknown = results.stream()
                .filter(result -> result.inputTokens() != null && result.estimatedCostUsd() == null).count();
        return unknown == 0 ? "" : " (coût inconnu pour " + unknown + " cas : modèle sans prix dans app.ai.pricing)";
    }

    private static String percent(double ratio) {
        return String.format(Locale.FRANCE, "%.0f %%", ratio * 100);
    }

    /** Une cellule de tableau Markdown ne supporte ni « | » ni retour à la ligne. */
    private static String cell(String text) {
        return text.replace("|", "/").replace("\n", " ");
    }
}
