package be.makerhub.report;

import java.time.LocalDate;
import java.util.Optional;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Accès à la table weekly_reports. L'auteur est chargé avec les rapports (@EntityGraph) : la liste et le détail
 * affichent son nom sans requête supplémentaire. La contrainte unique sur week_start sert aussi d'index au tri.
 */
public interface WeeklyReportRepository extends JpaRepository<WeeklyReport, Long> {

    /** Une page de rapports, la semaine la plus récente d'abord. */
    @EntityGraph(attributePaths = "generatedBy")
    Page<WeeklyReport> findAllByOrderByWeekStartDesc(Pageable pageable);

    @EntityGraph(attributePaths = "generatedBy")
    Optional<WeeklyReport> findWithAuthorById(Long id);

    Optional<WeeklyReport> findByWeekStart(LocalDate weekStart);

    boolean existsByWeekStart(LocalDate weekStart);
}
