package be.makerhub.company;

/**
 * Fiche de l'entreprise des données de démonstration (database/seed/R__demo_data.sql), pour les tests unitaires
 * qui simulent CompanyProfileService et pour les tests d'intégration qui lisent la base de test.
 */
public final class CompanyTestData {

    /** Mêmes valeurs que la base de test (seed). */
    public static final CompanyIdentity DEMO_COMPANY = new CompanyIdentity("Atelier Dupont",
            "Rue de l'Atelier 12", "1000", "Bruxelles", "Belgique", "BE 0123.456.789",
            "magasin@atelier-dupont.example", "+32 2 123 45 67");

    private CompanyTestData() {
    }
}
