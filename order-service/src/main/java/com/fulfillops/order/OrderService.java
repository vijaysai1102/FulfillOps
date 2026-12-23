package com.fulfillops.order;

import com.fulfillops.common.error.ApiException;
import com.fulfillops.common.security.CurrentUser;
import com.fulfillops.common.security.Permissions;
import com.fulfillops.common.web.CorrelationId;
import com.fulfillops.common.web.PageResponse;
import com.fulfillops.order.CatalogClient.CatalogProduct;
import com.fulfillops.order.OrderDtos.ActivityEntry;
import com.fulfillops.order.OrderDtos.CreateOrderRequest;
import com.fulfillops.order.OrderDtos.OrderLineRequest;
import com.fulfillops.order.OrderDtos.OrderResponse;
import com.fulfillops.order.OrderDtos.OrderSummaryResponse;
import com.fulfillops.order.OrderDtos.TimelineEntry;
import com.fulfillops.order.OrderDtos.TimelineResponse;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class OrderService {

    private static final DateTimeFormatter ORDER_DATE = DateTimeFormatter.BASIC_ISO_DATE;

    private final OrderRepository orders;
    private final OrderHistoryRepository history;
    private final SagaRepository sagas;
    private final OrderSaga saga;
    private final CatalogClient catalogClient;
    private final IdempotencyStore idempotencyStore;
    private final TransactionTemplate transactionTemplate;

    public OrderService(OrderRepository orders, OrderHistoryRepository history, SagaRepository sagas, OrderSaga saga,
                        CatalogClient catalogClient, IdempotencyStore idempotencyStore,
                        PlatformTransactionManager transactionManager) {
        this.orders = orders;
        this.history = history;
        this.sagas = sagas;
        this.saga = saga;
        this.catalogClient = catalogClient;
        this.idempotencyStore = idempotencyStore;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    /** The catalog is called outside the transaction so that no database connection waits for the network. */
    public CreationResult create(CurrentUser user, String accessToken, String idempotencyKey,
                                 CreateOrderRequest request) {
        String requestHash = idempotencyStore.hash(request);
        Optional<UUID> earlierOrder = idempotencyStore.findOrder(user.id(), idempotencyKey, requestHash);
        if (earlierOrder.isPresent()) {
            return new CreationResult(find(user, earlierOrder.get()), true);
        }
        Map<UUID, Integer> quantities = mergeQuantities(request.items());
        List<OrderItem> items = priceItems(quantities, catalogClient.findProducts(quantities.keySet(), accessToken));

        UUID orderId = UUID.randomUUID();
        OrderResponse created = transactionTemplate.execute(status -> {
            if (!idempotencyStore.claim(user.id(), idempotencyKey, requestHash, orderId)) {
                return null;
            }
            CustomerOrder order = orders.save(new CustomerOrder(orderId, nextOrderNumber(), user.id(), user.email(),
                    "USD", request.shippingAddress(), items, CorrelationId.currentOrGenerate()));
            saga.start(order, user.email());
            return OrderResponse.from(order);
        });
        if (created != null) {
            return new CreationResult(created, false);
        }
        UUID concurrentOrder = idempotencyStore.findOrder(user.id(), idempotencyKey, requestHash).orElseThrow();
        return new CreationResult(find(user, concurrentOrder), true);
    }

    public OrderResponse find(CurrentUser user, UUID orderId) {
        return transactionTemplate.execute(status -> OrderResponse.from(findVisible(user, orderId)));
    }

    @Transactional(readOnly = true)
    public PageResponse<OrderSummaryResponse> search(CurrentUser user, String search, OrderStatus status, Instant from,
                                                     Instant to, Pageable pageable) {
        UUID visibleCustomer = user.hasPermission(Permissions.ORDER_READ_ALL) ? null : user.id();
        return PageResponse.from(orders.findAll(OrderRepository.matching(visibleCustomer, search, status, from, to),
                pageable), OrderSummaryResponse::from);
    }

    @Transactional(readOnly = true)
    public TimelineResponse timeline(CurrentUser user, UUID orderId) {
        CustomerOrder order = findVisible(user, orderId);
        SagaInstance instance = sagas.findById(orderId).orElseThrow();
        return new TimelineResponse(orderId, order.getCorrelationId(), instance.getStep().name(),
                instance.getAttempts(), instance.getLastError(),
                history.findByOrderIdOrderById(orderId).stream().map(TimelineEntry::from).toList());
    }

    /** The permission check runs in its own transaction so the saga reads the order only after locking it. */
    public OrderResponse cancel(CurrentUser user, UUID orderId, String reason) {
        OrderResponse visible = find(user, orderId);
        if (!user.hasPermission(Permissions.ORDER_CANCEL_ALL) && !visible.customerId().equals(user.id())) {
            throw new AccessDeniedException("Only the owner or an administrator may cancel this order");
        }
        saga.cancel(orderId, reason == null || reason.isBlank() ? "Cancelled on request" : reason.trim(), user.email());
        return find(user, orderId);
    }

    @Transactional(readOnly = true)
    public PageResponse<ActivityEntry> activity(Pageable pageable) {
        return PageResponse.from(history.findAll(pageable), ActivityEntry::from);
    }

    /** Hidden orders are reported as missing so that callers cannot probe for other customers' IDs. */
    private CustomerOrder findVisible(CurrentUser user, UUID orderId) {
        return orders.findById(orderId)
                .filter(order -> user.hasPermission(Permissions.ORDER_READ_ALL)
                        || order.getCustomerId().equals(user.id()))
                .orElseThrow(() -> ApiException.notFound("Order", orderId));
    }

    private static Map<UUID, Integer> mergeQuantities(List<OrderLineRequest> lines) {
        return lines.stream().collect(Collectors.toMap(OrderLineRequest::productId, OrderLineRequest::quantity,
                Math::addExact, LinkedHashMap::new));
    }

    static List<OrderItem> priceItems(Map<UUID, Integer> quantities, List<CatalogProduct> products) {
        Map<UUID, CatalogProduct> productsById =
                products.stream().collect(Collectors.toMap(CatalogProduct::id, Function.identity()));
        return quantities.entrySet().stream().map(line -> {
            CatalogProduct product = productsById.get(line.getKey());
            if (product == null || !product.isOrderable()) {
                throw ApiException.unprocessable("PRODUCT_NOT_ORDERABLE", "Product "
                        + (product == null ? line.getKey() : product.sku()) + " cannot be ordered");
            }
            return new OrderItem(product.id(), product.sku(), product.name(), product.price(), line.getValue());
        }).toList();
    }

    private String nextOrderNumber() {
        return "FO-%s-%06d".formatted(LocalDate.now(ZoneOffset.UTC).format(ORDER_DATE), orders.nextOrderSequence());
    }

    public record CreationResult(OrderResponse order, boolean replayed) {
    }
}
