package be.makerhub.company;

/**
 * Fiche de l'entreprise des données de démonstration (database/seed/R__demo_data.sql), pour les tests unitaires
 * qui simulent CompanyProfileService et pour les tests d'intégration qui lisent la base de test.
 */
public final class CompanyTestData {

    /** Mêmes valeurs que la base de test (seed). */
    public static final CompanyIdentity DEMO_COMPANY = new CompanyIdentity("Imprim3D",
            "Rue de l'Atelier 12", "1000", "Bruxelles", "Belgique", "BE 0123.456.789",
            "magasin@imprim3d.example", "+32 2 123 45 67");

    private CompanyTestData() {
    }
}
