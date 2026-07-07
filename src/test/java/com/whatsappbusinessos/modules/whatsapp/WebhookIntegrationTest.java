package com.whatsappbusinessos.modules.whatsapp;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.whatsappbusinessos.integration.BaseIntegrationTest;
import com.whatsappbusinessos.modules.inbox.repository.ConversationRepository;
import com.whatsappbusinessos.modules.inbox.repository.MessageRepository;
import com.whatsappbusinessos.modules.organisation.entity.Organisation;
import com.whatsappbusinessos.modules.organisation.repository.OrganisationRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@DisplayName("WhatsApp Webhook Integration Tests")
class WebhookIntegrationTest extends BaseIntegrationTest {

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired OrganisationRepository organisationRepository;
    @Autowired ConversationRepository conversationRepository;
    @Autowired MessageRepository messageRepository;

    private Organisation testOrg;
    private static final String PHONE_NUMBER_ID = "12345678901";

    @BeforeEach
    void setup() {
        messageRepository.deleteAll();
        conversationRepository.deleteAll();
        organisationRepository.deleteAll();

        testOrg = Organisation.builder()
                .name("Test Logistics Ltd")
                .slug("test-logistics")
                .whatsAppNumbers(List.of(PHONE_NUMBER_ID))
                .build();
        testOrg.setOrganisationId(testOrg.getId());
        testOrg = organisationRepository.save(testOrg);
    }

    @Test
    @DisplayName("GET /webhooks/whatsapp - should verify webhook challenge")
    void shouldVerifyWebhookChallenge() throws Exception {
        mockMvc.perform(get("/api/v1/webhooks/whatsapp")
                        .param("hub.mode", "subscribe")
                        .param("hub.challenge", "abc123challenge")
                        .param("hub.verify_token", "dev-webhook-token"))
                .andExpect(status().isOk())
                .andExpect(content().string("abc123challenge"));
    }

    @Test
    @DisplayName("GET /webhooks/whatsapp - should reject wrong verify token")
    void shouldRejectWrongVerifyToken() throws Exception {
        mockMvc.perform(get("/api/v1/webhooks/whatsapp")
                        .param("hub.mode", "subscribe")
                        .param("hub.challenge", "abc123challenge")
                        .param("hub.verify_token", "wrong-token"))
                .andExpect(status().isUnprocessableEntity());
    }

    @Test
    @DisplayName("POST /webhooks/whatsapp - should process inbound message and create conversation")
    void shouldProcessInboundMessageAndCreateConversation() throws Exception {
        String webhookPayload = buildInboundMessagePayload(
                PHONE_NUMBER_ID, "+2348012345678", "Bello Musa", "Hello, I need help with my delivery");

        mockMvc.perform(post("/api/v1/webhooks/whatsapp")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(webhookPayload))
                .andExpect(status().isOk())
                .andExpect(content().string("OK"));

        // Allow async processing to complete
        Thread.sleep(500);

        // Verify conversation was created
        long conversationCount = conversationRepository.count();
        assertThat(conversationCount).isGreaterThanOrEqualTo(1);

        // Verify message was persisted
        long messageCount = messageRepository.count();
        assertThat(messageCount).isGreaterThanOrEqualTo(1);
    }

    @Test
    @DisplayName("POST /webhooks/whatsapp - should return 200 even for empty payload (keepalive)")
    void shouldReturn200ForEmptyPayload() throws Exception {
        mockMvc.perform(post("/api/v1/webhooks/whatsapp")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("POST /webhooks/whatsapp - should deduplicate messages with same waMessageId")
    void shouldDeduplicateMessages() throws Exception {
        String waMessageId = "wamid.unique123";
        String payload = buildInboundMessagePayloadWithId(
                PHONE_NUMBER_ID, "+2348099887766", "Test User",
                "Duplicate message", waMessageId);

        // Send same webhook twice (simulating Meta retry)
        mockMvc.perform(post("/api/v1/webhooks/whatsapp")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/webhooks/whatsapp")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isOk());

        Thread.sleep(500);

        // Only one message should be persisted
        long messageCount = messageRepository.findAll().stream()
                .filter(m -> waMessageId.equals(m.getWaMessageId()))
                .count();
        assertThat(messageCount).isEqualTo(1);
    }

    // ── Payload builders ──────────────────────────────────────

    private String buildInboundMessagePayload(String phoneNumberId, String from,
                                               String name, String body) {
        return buildInboundMessagePayloadWithId(phoneNumberId, from, name, body,
                "wamid." + java.util.UUID.randomUUID());
    }

    private String buildInboundMessagePayloadWithId(String phoneNumberId, String from,
                                                     String name, String body, String msgId) {
        return """
                {
                  "object": "whatsapp_business_account",
                  "entry": [{
                    "id": "entry-id-001",
                    "changes": [{
                      "field": "messages",
                      "value": {
                        "messaging_product": "whatsapp",
                        "metadata": {
                          "display_phone_number": "08000000000",
                          "phone_number_id": "%s"
                        },
                        "contacts": [{
                          "profile": { "name": "%s" },
                          "wa_id": "%s"
                        }],
                        "messages": [{
                          "id": "%s",
                          "from": "%s",
                          "timestamp": "1700000000",
                          "type": "text",
                          "text": { "body": "%s" }
                        }]
                      }
                    }]
                  }]
                }
                """.formatted(phoneNumberId, name, from.replace("+", ""), msgId, from, body);
    }
}
