package be.makerhub;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

/**
 * Vérifie que l'application démarre : configuration Spring valide et migrations Flyway appliquées.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class MakerHubApplicationTests {

	@Test
	void contextLoads() {
	}

}
