package com.whatsappbusinessos.modules.broadcast.service;

import com.whatsappbusinessos.common.exception.WbosExceptions.*;
import com.whatsappbusinessos.modules.broadcast.dto.BroadcastDtos.*;
import com.whatsappbusinessos.modules.broadcast.entity.BroadcastCampaign;
import com.whatsappbusinessos.modules.broadcast.repository.BroadcastCampaignRepository;
import com.whatsappbusinessos.modules.customer.entity.Customer;
import com.whatsappbusinessos.modules.customer.repository.CustomerRepository;
import com.whatsappbusinessos.modules.organisation.entity.Organisation;
import com.whatsappbusinessos.modules.organisation.repository.OrganisationRepository;
import com.whatsappbusinessos.modules.whatsapp.client.WhatsAppBspClient;
import com.whatsappbusinessos.modules.whatsapp.dto.WhatsAppDtos.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.scheduling.annotation.Async;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Broadcast service — campaign management and async delivery.
 *
 * Delivery strategy:
 * - Audience is resolved from filters at launch time (not draft time)
 * - Messages are sent asynchronously via @Async to avoid blocking the HTTP thread
 * - Rate limiting is applied between sends to respect Meta API limits
 * - Opt-out customers are permanently excluded (enforced in customer query)
 * - Failed sends are counted and available in campaign analytics
 *
 * Phase 2: Replace @Async with RabbitMQ worker for robust retry + DLQ
 */
@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class BroadcastService {

    private final BroadcastCampaignRepository campaignRepository;
    private final CustomerRepository customerRepository;
    private final OrganisationRepository organisationRepository;
    private final WhatsAppBspClient bspClient;

    // ── Campaign CRUD ─────────────────────────────────────────

    @Transactional
    @PreAuthorize("hasAnyAuthority('OWNER', 'ADMIN')")
    public CampaignResponse createCampaign(UUID organisationId, CreateCampaignRequest request) {
        BroadcastCampaign campaign = BroadcastCampaign.builder()
                .name(request.getName())
                .templateName(request.getTemplateName())
                .audienceFilter(request.getAudienceFilter())
                .messageBody(request.getMessageBody())
                .scheduledAt(request.getScheduledAt())
                .status(request.getScheduledAt() != null
                        ? BroadcastCampaign.CampaignStatus.SCHEDULED
                        : BroadcastCampaign.CampaignStatus.DRAFT)
                .organisationId(organisationId)
                .build();

        return toResponse(campaignRepository.save(campaign));
    }

    public Page<CampaignResponse> listCampaigns(UUID organisationId, Pageable pageable) {
        return campaignRepository.findByOrganisationId(organisationId, pageable)
                .map(this::toResponse);
    }

    public CampaignResponse getCampaign(UUID organisationId, UUID campaignId) {
        return toResponse(findCampaign(organisationId, campaignId));
    }

    // ── Campaign Launch ───────────────────────────────────────

    @Transactional
    @PreAuthorize("hasAnyAuthority('OWNER', 'ADMIN')")
    public CampaignResponse launchCampaign(UUID organisationId, UUID campaignId) {
        BroadcastCampaign campaign = findCampaign(organisationId, campaignId);

        if (!campaign.canBeLaunched()) {
            throw new BusinessRuleException(
                    "Campaign cannot be launched. Current status: " + campaign.getStatus());
        }

        if (campaign.getTemplateName() == null || campaign.getTemplateName().isBlank()) {
            throw new BusinessRuleException(
                    "Broadcast campaigns must use a WhatsApp-approved template.");
        }

        // Resolve audience — opt-out customers always excluded
        List<Customer> audience = resolveAudience(organisationId, campaign);
        campaign.setTotalRecipients(audience.size());
        campaign.setStatus(BroadcastCampaign.CampaignStatus.SENDING);
        campaign.setStartedAt(Instant.now());
        campaignRepository.save(campaign);

        log.info("Launching campaign '{}' (id={}) to {} recipients",
                campaign.getName(), campaign.getId(), audience.size());

        // Send asynchronously — returns immediately to caller
        deliverCampaignAsync(campaign, audience);

        return toResponse(campaign);
    }

    @Transactional
    @PreAuthorize("hasAnyAuthority('OWNER', 'ADMIN')")
    public CampaignResponse pauseCampaign(UUID organisationId, UUID campaignId) {
        BroadcastCampaign campaign = findCampaign(organisationId, campaignId);

        if (campaign.getStatus() != BroadcastCampaign.CampaignStatus.SENDING) {
            throw new BusinessRuleException("Only SENDING campaigns can be paused.");
        }

        campaign.setStatus(BroadcastCampaign.CampaignStatus.PAUSED);
        return toResponse(campaignRepository.save(campaign));
    }

    // ── Async delivery ────────────────────────────────────────

    @Async("broadcastExecutor")
    @Transactional
    public void deliverCampaignAsync(BroadcastCampaign campaign, List<Customer> audience) {
        String phoneNumberId = resolvePhoneNumberId(campaign.getOrganisationId());
        int sent = 0, failed = 0;

        for (Customer customer : audience) {
            // Check if campaign was paused/cancelled between sends
            BroadcastCampaign current = campaignRepository.findById(campaign.getId()).orElse(null);
            if (current == null || current.getStatus() == BroadcastCampaign.CampaignStatus.PAUSED
                    || current.getStatus() == BroadcastCampaign.CampaignStatus.CANCELLED) {
                log.info("Campaign {} stopped mid-delivery (status={})",
                        campaign.getId(), current != null ? current.getStatus() : "deleted");
                break;
            }

            try {
                SendMessageResponse response = bspClient.sendTemplateMessage(
                        SendTemplateRequest.builder()
                                .phoneNumberId(phoneNumberId)
                                .recipientPhone(customer.getPhoneNumber())
                                .templateName(campaign.getTemplateName())
                                .languageCode("en")
                                .build());

                if (response.isSuccessful()) {
                    sent++;
                } else {
                    failed++;
                    log.warn("Template send failed for customer={}: {}",
                            customer.getId(), response.getErrorMessage());
                }

                // Rate limiting: ~80 messages/second to stay within Meta limits
                Thread.sleep(12);

            } catch (Exception e) {
                failed++;
                log.error("Error sending to customer={}: {}", customer.getId(), e.getMessage());
            }
        }

        // Update final counters
        campaign.setSentCount(sent);
        campaign.setFailedCount(failed);
        campaign.setStatus(BroadcastCampaign.CampaignStatus.COMPLETED);
        campaign.setCompletedAt(Instant.now());
        campaignRepository.save(campaign);

        log.info("Campaign {} complete: sent={}, failed={}", campaign.getId(), sent, failed);
    }

    // ── Private helpers ───────────────────────────────────────

    private BroadcastCampaign findCampaign(UUID organisationId, UUID campaignId) {
        return campaignRepository.findByIdAndOrganisationId(campaignId, organisationId)
                .orElseThrow(() -> new ResourceNotFoundException("BroadcastCampaign", campaignId));
    }

    private List<Customer> resolveAudience(UUID organisationId, BroadcastCampaign campaign) {
        // Simplified: return all non-opted-out customers
        // Production: parse audienceFilter JSONB and build dynamic query
        return customerRepository.findAll().stream()
                .filter(c -> c.getOrganisationId().equals(organisationId))
                .filter(c -> !c.isOptOut())
                .toList();
    }

    private String resolvePhoneNumberId(UUID organisationId) {
        return organisationRepository.findById(organisationId)
                .filter(o -> !o.getWhatsAppNumbers().isEmpty())
                .map(o -> o.getWhatsAppNumbers().get(0))
                .orElseThrow(() -> new BusinessRuleException(
                        "No WhatsApp number configured for this organisation."));
    }

    private CampaignResponse toResponse(BroadcastCampaign campaign) {
        return CampaignResponse.builder()
                .id(campaign.getId())
                .name(campaign.getName())
                .templateName(campaign.getTemplateName())
                .status(campaign.getStatus().name())
                .totalRecipients(campaign.getTotalRecipients())
                .sentCount(campaign.getSentCount())
                .deliveredCount(campaign.getDeliveredCount())
                .readCount(campaign.getReadCount())
                .failedCount(campaign.getFailedCount())
                .deliveryRate(campaign.getDeliveryRate())
                .readRate(campaign.getReadRate())
                .scheduledAt(campaign.getScheduledAt())
                .startedAt(campaign.getStartedAt())
                .completedAt(campaign.getCompletedAt())
                .createdAt(campaign.getCreatedAt())
                .build();
    }
}
