package com.whatsappbusinessos.modules.customer.service;

import com.whatsappbusinessos.common.exception.WbosExceptions.*;
import com.whatsappbusinessos.common.response.PagedResponse;
import com.whatsappbusinessos.modules.customer.dto.CustomerDtos.*;
import com.whatsappbusinessos.modules.customer.entity.Customer;
import com.whatsappbusinessos.modules.customer.repository.CustomerRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class CustomerService {

    private final CustomerRepository customerRepository;

    public PagedResponse<CustomerResponse> listCustomers(UUID organisationId, String query,
                                                          String label, Pageable pageable) {
        Page<Customer> page;
        if (query != null && !query.isBlank()) {
            page = customerRepository.searchByOrganisation(organisationId, query, pageable);
        } else if (label != null && !label.isBlank()) {
            page = customerRepository.findByLabel(organisationId, label, pageable);
        } else {
            page = customerRepository.findAllByOrganisationId(organisationId, pageable);
        }
        return PagedResponse.of(page.map(this::toResponse));
    }

    public CustomerResponse getCustomer(UUID organisationId, UUID customerId) {
        Customer customer = customerRepository.findById(customerId)
                .filter(c -> c.getOrganisationId().equals(organisationId))
                .orElseThrow(() -> new ResourceNotFoundException("Customer", customerId));
        return toResponse(customer);
    }

    @Transactional
    public CustomerResponse updateCustomer(UUID organisationId, UUID customerId,
                                            UpdateCustomerRequest request) {
        Customer customer = customerRepository.findById(customerId)
                .filter(c -> c.getOrganisationId().equals(organisationId))
                .orElseThrow(() -> new ResourceNotFoundException("Customer", customerId));

        if (request.getFullName()     != null) customer.setFullName(request.getFullName());
        if (request.getEmail()        != null) customer.setEmail(request.getEmail());
        if (request.getLocation()     != null) customer.setLocation(request.getLocation());
        if (request.getLabels()       != null) customer.setLabels(request.getLabels());
        if (request.getCustomFields() != null) customer.getCustomFields().putAll(request.getCustomFields());

        return toResponse(customerRepository.save(customer));
    }

    @Transactional
    public void optOut(UUID organisationId, UUID customerId) {
        Customer customer = customerRepository.findById(customerId)
                .filter(c -> c.getOrganisationId().equals(organisationId))
                .orElseThrow(() -> new ResourceNotFoundException("Customer", customerId));
        customerRepository.markOptOut(customer.getId());
    }

    private CustomerResponse toResponse(Customer c) {
        return CustomerResponse.builder()
                .id(c.getId())
                .phoneNumber(c.getPhoneNumber())
                .fullName(c.getFullName())
                .displayName(c.getDisplayName())
                .email(c.getEmail())
                .location(c.getLocation())
                .waProfileName(c.getWaProfileName())
                .labels(c.getLabels())
                .customFields(c.getCustomFields())
                .optOut(c.isOptOut())
                .engagementScore(c.getEngagementScore())
                .lastInteractionAt(c.getLastInteractionAt())
                .createdAt(c.getCreatedAt())
                .build();
    }
}
