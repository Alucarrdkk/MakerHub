package be.makerhub.supplier;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * Fournisseur chez qui l'atelier commande ses produits, correspondant à la table {@code suppliers} (migration V2).
 */
@Entity
@Table(name = "suppliers")
public class Supplier {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // Unicité (insensible à la casse) garantie par l'index uq_suppliers_name de la migration V2
    @Column(nullable = false, length = 100)
    private String name;

    @Column(length = 150)
    private String email;

    @Column(length = 30)
    private String phone;

    // Délai HABITUEL du fournisseur, en jours (V13) : seulement la valeur proposée à la création d'un produit.
    // Aucun calcul ne le lit : chaque produit porte son propre délai (Product.leadTimeDays). Le modifier ne
    // change donc pas les produits existants.
    @Column(name = "lead_time_days", nullable = false)
    private int leadTimeDays;

    /** Constructeur vide exigé par JPA. */
    protected Supplier() {
    }

    public Supplier(String name, String email, String phone, int leadTimeDays) {
        this.name = name;
        this.email = email;
        this.phone = phone;
        this.leadTimeDays = leadTimeDays;
    }

    public Long getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getEmail() {
        return email;
    }

    public void setEmail(String email) {
        this.email = email;
    }

    public String getPhone() {
        return phone;
    }

    public void setPhone(String phone) {
        this.phone = phone;
    }

    public int getLeadTimeDays() {
        return leadTimeDays;
    }

    public void setLeadTimeDays(int leadTimeDays) {
        this.leadTimeDays = leadTimeDays;
    }
}
