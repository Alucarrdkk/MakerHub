package be.makerhub.company;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import be.makerhub.user.User;

/**
 * Fiche de l'entreprise cliente (celle qui commande), correspondant à la table {@code company_profile} (migration V11).
 * À ne pas confondre avec Prévistock, le nom du LOGICIEL.
 * La table n'a qu'UNE ligne (id = 1, garanti par la base) : elle est créée par la migration, jamais par l'application.
 */
@Entity
@Table(name = "company_profile")
public class CompanyProfile {

    /** Identifiant de la seule ligne de la fiche. */
    public static final short SINGLE_ROW_ID = 1;

    /**
     * Nom provisoire inséré par la migration V11 : tant qu'il n'est pas remplacé, la fiche est à compléter
     * (needsSetup). Constante partagée pour que la migration et le code désignent bien la même valeur.
     */
    public static final String PLACEHOLDER_NAME = "Mon entreprise";

    @Id
    private Short id;

    @Column(name = "name", nullable = false, length = 120)
    private String name;

    // Coordonnées facultatives : null = non renseignée (jamais une chaîne vide, voir CompanyProfileService)
    @Column(name = "address_line", length = 200)
    private String addressLine;

    @Column(name = "postal_code", length = 20)
    private String postalCode;

    @Column(name = "city", length = 100)
    private String city;

    @Column(name = "country", length = 100)
    private String country;

    @Column(name = "vat_number", length = 30)
    private String vatNumber;

    @Column(name = "email", length = 254)
    private String email;

    @Column(name = "phone", length = 30)
    private String phone;

    // Null tant que la fiche d'origine n'a jamais été modifiée
    @Column(name = "updated_at")
    private Instant updatedAt;

    // Facultatif en base : devient null si le compte de l'auteur est supprimé (ON DELETE SET NULL)
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "updated_by")
    private User updatedBy;

    /** Constructeur vide exigé par JPA. */
    protected CompanyProfile() {
    }

    /**
     * Remplace toute la fiche et enregistre l'auteur et l'instant de la modification.
     *
     * @param identity valeurs déjà nettoyées par CompanyProfileService (nom sans espaces autour, vides → null)
     */
    public void update(CompanyIdentity identity, User author, Instant at) {
        this.name = identity.name();
        this.addressLine = identity.addressLine();
        this.postalCode = identity.postalCode();
        this.city = identity.city();
        this.country = identity.country();
        this.vatNumber = identity.vatNumber();
        this.email = identity.email();
        this.phone = identity.phone();
        this.updatedBy = author;
        // Tronqué à la microseconde, la précision de PostgreSQL : la date renvoyée est identique à celle relue ensuite
        this.updatedAt = at.truncatedTo(ChronoUnit.MICROS);
    }

    /** Copie immuable de la fiche, pour le PDF des bons et les consignes de l'IA. */
    public CompanyIdentity toIdentity() {
        return new CompanyIdentity(name, addressLine, postalCode, city, country, vatNumber, email, phone);
    }

    public Short getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public String getAddressLine() {
        return addressLine;
    }

    public String getPostalCode() {
        return postalCode;
    }

    public String getCity() {
        return city;
    }

    public String getCountry() {
        return country;
    }

    public String getVatNumber() {
        return vatNumber;
    }

    public String getEmail() {
        return email;
    }

    public String getPhone() {
        return phone;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public User getUpdatedBy() {
        return updatedBy;
    }
}
