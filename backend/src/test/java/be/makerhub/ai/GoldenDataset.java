package be.makerhub.ai;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.List;

import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * Jeu de référence (golden dataset) de l'assistant : src/test/resources/golden/assistant-golden.json.
 * Une propriété inconnue fait échouer la lecture : une attente mal orthographiée (« sorces ») ne serait sinon
 * jamais vérifiée, sans que personne le remarque.
 */
record GoldenDataset(String description, List<GoldenCase> cases) {

    static final String RESOURCE = "/golden/assistant-golden.json";

    GoldenDataset {
        cases = cases == null ? List.of() : List.copyOf(cases);
    }

    static GoldenDataset load() {
        JsonMapper mapper = JsonMapper.builder().enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build();
        try (InputStream json = GoldenDataset.class.getResourceAsStream(RESOURCE)) {
            if (json == null) {
                throw new IllegalStateException("Jeu de référence introuvable : " + RESOURCE);
            }
            return mapper.readValue(json, GoldenDataset.class);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
