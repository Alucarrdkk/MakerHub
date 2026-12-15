package be.makerhub.company;

import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Accès à la table company_profile (une seule ligne, lue par sa clé primaire).
 */
public interface CompanyProfileRepository extends JpaRepository<CompanyProfile, Short> {
}
