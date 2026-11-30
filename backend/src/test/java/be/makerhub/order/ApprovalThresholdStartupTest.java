package be.makerhub.order;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.math.BigDecimal;
import java.time.Clock;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import be.makerhub.product.ProductService;
import be.makerhub.supplier.SupplierService;
import be.makerhub.user.UserService;

/**
 * Lecture du seuil d'approbation au démarrage, par Spring, depuis la propriété app.orders.approval-threshold
 * (variable ORDER_APPROVAL_THRESHOLD en production). Petit contexte limité à PurchaseOrderService, ses
 * dépendances étant simulées : aucune base, aucun serveur, démarrage en quelques millisecondes.
 */
class ApprovalThresholdStartupTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withBean(PurchaseOrderRepository.class, () -> mock(PurchaseOrderRepository.class))
            .withBean(PurchaseOrderLineRepository.class, () -> mock(PurchaseOrderLineRepository.class))
            .withBean(SupplierService.class, () -> mock(SupplierService.class))
            .withBean(ProductService.class, () -> mock(ProductService.class))
            .withBean(UserService.class, () -> mock(UserService.class))
            .withBean(Clock.class, Clock::systemUTC)
            .withUserConfiguration(PurchaseOrderService.class);

    @Test
    void positiveThreshold_isLoadedWithTwoDecimals() {
        contextRunner.withPropertyValues("app.orders.approval-threshold=750")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context.getBean(PurchaseOrderService.class).approvalThreshold())
                            .isEqualTo(new BigDecimal("750.00"));
                });
    }

    /** Zéro est permis : tout bon non vide doit alors être approuvé. */
    @Test
    void zeroThreshold_isAccepted() {
        contextRunner.withPropertyValues("app.orders.approval-threshold=0")
                .run(context -> assertThat(context.getBean(PurchaseOrderService.class).approvalThreshold())
                        .isEqualTo(new BigDecimal("0.00")));
    }

    /** Un seuil négatif empêche le démarrage, avec un message qui nomme la propriété et la variable. */
    @Test
    void negativeThreshold_preventsTheStartWithAClearMessage() {
        contextRunner.withPropertyValues("app.orders.approval-threshold=-0.01")
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure())
                            .rootCause()
                            .isInstanceOf(IllegalStateException.class)
                            .hasMessageContaining("app.orders.approval-threshold")
                            .hasMessageContaining("ORDER_APPROVAL_THRESHOLD")
                            .hasMessageContaining("-0.01");
                });
    }

    /** Sans valeur (ni défaut), l'application ne démarre pas non plus : le seuil n'a pas de valeur cachée dans le code. */
    @Test
    void missingThreshold_preventsTheStart() {
        contextRunner.run(context -> assertThat(context).hasFailed());
    }
}
