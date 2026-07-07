package com.whatsappbusinessos.modules.customer.controller;

import com.whatsappbusinessos.common.response.ApiResponse;
import com.whatsappbusinessos.common.response.PagedResponse;
import com.whatsappbusinessos.common.util.SecurityUtils;
import com.whatsappbusinessos.modules.customer.dto.CustomerDtos.*;
import com.whatsappbusinessos.modules.customer.service.CustomerService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/customers")
@RequiredArgsConstructor
@Tag(name = "Customers (CRM)", description = "Customer profile management, labelling, and segmentation")
public class CustomerController {

    private final CustomerService customerService;

    @GetMapping
    @Operation(
            summary = "List and search customers",
            description = """
                    Returns paginated customer list for the organisation.
                    Use `q` parameter for full-text search across name, phone, and email.
                    Use `label` to filter by a specific label.
                    """
    )
    public ResponseEntity<ApiResponse<PagedResponse<CustomerResponse>>> listCustomers(
            @Parameter(description = "Search query (name, phone, email)") @RequestParam(required = false) String q,
            @Parameter(description = "Filter by label") @RequestParam(required = false) String label,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {

        UUID orgId = SecurityUtils.getCurrentOrganisationId();
        return ResponseEntity.ok(ApiResponse.success(
                customerService.listCustomers(orgId, q, label, PageRequest.of(page, size))));
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get customer profile", description = "Returns full customer profile including labels and custom fields.")
    public ResponseEntity<ApiResponse<CustomerResponse>> getCustomer(@PathVariable UUID id) {
        UUID orgId = SecurityUtils.getCurrentOrganisationId();
        return ResponseEntity.ok(ApiResponse.success(customerService.getCustomer(orgId, id)));
    }

    @PutMapping("/{id}")
    @Operation(summary = "Update customer profile", description = "Update name, email, labels, or custom fields.")
    public ResponseEntity<ApiResponse<CustomerResponse>> updateCustomer(
            @PathVariable UUID id,
            @Valid @RequestBody UpdateCustomerRequest request) {

        UUID orgId = SecurityUtils.getCurrentOrganisationId();
        return ResponseEntity.ok(ApiResponse.success(
                customerService.updateCustomer(orgId, id, request),
                "Customer updated successfully"));
    }

    @PostMapping("/{id}/opt-out")
    @Operation(
            summary = "Opt customer out of broadcasts",
            description = "Permanently excludes this customer from all future broadcast campaigns."
    )
    public ResponseEntity<ApiResponse<Void>> optOut(@PathVariable UUID id) {
        UUID orgId = SecurityUtils.getCurrentOrganisationId();
        customerService.optOut(orgId, id);
        return ResponseEntity.ok(ApiResponse.successMessage("Customer opted out of broadcasts successfully"));
    }
}
