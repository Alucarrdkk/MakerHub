package be.makerhub.ai;

import java.io.IOException;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;

import okhttp3.Interceptor;
import okhttp3.MediaType;
import okhttp3.Protocol;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;
import okio.Buffer;

/**
 * Faux serveur de l'API Anthropic, SANS réseau : un intercepteur OkHttp branché dans le client HTTP du vrai
 * AnthropicChatModel. Il garde chaque requête (corps JSON et en-têtes) exactement telle que le SDK l'aurait
 * envoyée, et répond par des corps JSON écrits d'avance (format de l'API Messages).
 *
 * Il permet de vérifier ce qui partirait réellement vers Claude (modèle, max_tokens, absence de temperature,
 * top_p, top_k, tool_choice) et de rejouer les vraies raisons de fin de Claude (refusal, max_tokens).
 */
public final class FakeAnthropicApi implements Interceptor {

    private static final MediaType JSON = MediaType.get("application/json");

    private final Queue<String> responses = new ConcurrentLinkedQueue<>();
    private final List<Request> requests = new CopyOnWriteArrayList<>();
    private final List<String> requestBodies = new CopyOnWriteArrayList<>();

    public FakeAnthropicApi thenRespond(String messageJson) {
        responses.add(messageJson);
        return this;
    }

    /** Réponse texte de Claude, avec sa raison de fin (end_turn, max_tokens, refusal…). */
    public FakeAnthropicApi thenText(String text, String stopReason) {
        return thenRespond(message("[{\"type\":\"text\",\"text\":\"" + text + "\"}]", stopReason));
    }

    /** Claude demande un appel d'outil (stop_reason tool_use). */
    public FakeAnthropicApi thenToolUse(String id, String toolName, String inputJson) {
        return thenRespond(message("[{\"type\":\"tool_use\",\"id\":\"" + id + "\",\"name\":\"" + toolName
                + "\",\"input\":" + inputJson + "}]", "tool_use"));
    }

    /** Corps complet d'un message de l'API, contenu (tableau JSON de blocs) et raison de fin donnés. */
    public static String message(String contentJson, String stopReason) {
        return """
                {"id":"msg_test","type":"message","role":"assistant","model":"claude-opus-5-5",
                 "content":%s,"stop_reason":"%s","stop_sequence":null,
                 "usage":{"input_tokens":120,"output_tokens":30}}""".formatted(contentJson, stopReason);
    }

    @Override
    public Response intercept(Chain chain) throws IOException {
        Request request = chain.request();
        requests.add(request);
        requestBodies.add(bodyOf(request));
        String body = responses.poll();
        if (body == null) {
            throw new AssertionError("Requête vers l'API Anthropic non prévue par le test : " + request.url());
        }
        // On ne rappelle jamais chain.proceed(...) : aucune connexion réseau n'est ouverte
        return new Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .header("Content-Type", "application/json")
                .body(ResponseBody.create(body, JSON))
                .build();
    }

    public List<String> requestBodies() {
        return List.copyOf(requestBodies);
    }

    public List<Request> requests() {
        return List.copyOf(requests);
    }

    private static String bodyOf(Request request) throws IOException {
        if (request.body() == null) {
            return "";
        }
        Buffer buffer = new Buffer();
        request.body().writeTo(buffer);
        return buffer.readUtf8();
    }
}
