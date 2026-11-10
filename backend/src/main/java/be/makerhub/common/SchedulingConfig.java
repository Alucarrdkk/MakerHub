package be.makerhub.common;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Active les tâches planifiées (@Scheduled), comme la vérification quotidienne des notifications.
 * Classe dédiée plutôt qu'une annotation sur la classe principale : on voit d'un coup d'œil où
 * la planification est activée, et la configuration reste regroupée dans le paquet common.
 */
@Configuration
@EnableScheduling
public class SchedulingConfig {
}
