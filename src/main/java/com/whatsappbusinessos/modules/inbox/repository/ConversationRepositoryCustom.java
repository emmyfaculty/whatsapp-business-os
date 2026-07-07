package com.whatsappbusinessos.modules.inbox.repository;

import com.whatsappbusinessos.modules.inbox.dto.InboxDtos.ConversationFilter;
import com.whatsappbusinessos.modules.inbox.entity.Conversation;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.UUID;

public interface ConversationRepositoryCustom {
    Page<Conversation> findWithFilters(UUID organisationId, ConversationFilter filter, Pageable pageable);
}
