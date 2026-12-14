package be.makerhub.mcp;

import org.springframework.ai.tool.ToolCallbackProvider;
import org.springframework.ai.tool.method.MethodToolCallbackProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Serveur MCP (Model Context Protocol) : ce que Prévistock publie pour un client IA externe.
 * Le transport (point d'accès /api/mcp, protocole sans état) est réglé dans application.yaml
 * (spring.ai.mcp.server) ; la sécurité est celle de toute l'API (jeton JWT obligatoire, SecurityConfig).
 *
 * Ce bean est la SEULE source d'outils du serveur : Spring AI publie chaque bean ToolCallbackProvider ou
 * ToolCallback de l'application, et aucun autre n'existe. Les 9 outils de l'assistant (AssistantTools) ne sont
 * volontairement PAS publiés : ils ne sont pas des beans ToolCallback (l'assistant les passe à chaque question),
 * certains attendent le contexte d'une question de l'assistant, et l'un d'eux (prepareDraftOrder) écrit un
 * brouillon. Le scanner d'annotations MCP (@McpTool...) est désactivé dans application.yaml pour la même raison :
 * rien ne doit être publié par accident.
 *
 * L'assistant intégré ne reçoit pas cet outil en double : ses ChatClient sont construits par AiConfig, sans outils
 * par défaut, et AssistantService leur passe uniquement AssistantTools. Seule trace côté assistant : Spring AI
 * inscrit aussi ce fournisseur dans le résolveur d'outils partagé ; l'outil n'est jamais proposé au modèle (les
 * outils proposés viennent de chaque question) et, portant le même nom, c'est celui de l'assistant qui est trouvé.
 */
@Configuration
public class McpServerConfig {

    @Bean
    ToolCallbackProvider mcpToolCallbacks(StockMcpTools stockMcpTools) {
        return MethodToolCallbackProvider.builder().toolObjects(stockMcpTools).build();
    }
}
