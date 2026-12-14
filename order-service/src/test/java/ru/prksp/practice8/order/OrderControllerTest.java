package ru.prksp.practice8.order;

import java.math.BigDecimal;

import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class OrderControllerTest {
    private final OrderStore store = mock(OrderStore.class);
    private final SupplierClient suppliers = mock(SupplierClient.class);
    private final DeliveryClient deliveries = mock(DeliveryClient.class);
    private final OrderController controller = new OrderController(store, suppliers, deliveries);

    @Test
    void createsAnOrderWithSupplierPriceAndSameRequestId() {
        var price = new BigDecimal("345.00");
        var product = new SupplierClient.Product(101, "Бумага А4", price, true);
        var order = new OrderStore.Order(7, 101, "Бумага А4", 2, price, new BigDecimal("690.00"), "адрес");
        when(suppliers.find(101, "test-7")).thenReturn(product);
        when(store.create(product, 2, "адрес", "test-7")).thenReturn(order);

        var response = controller.create(new OrderController.NewOrder(101, 2, " адрес "), "test-7");

        assertThat(response.getStatusCode().value()).isEqualTo(201);
        assertThat(response.getHeaders().getLocation()).hasToString("/api/orders/7");
        assertThat(response.getBody().amount()).isEqualByComparingTo("690.00");
        verify(store).create(product, 2, "адрес", "test-7");
    }

    @Test
    void rejectsUnavailableProductBeforeSaving() {
        when(suppliers.find(103, "test-8"))
                .thenReturn(new SupplierClient.Product(103, "Маркеры", BigDecimal.TEN, false));

        assertThatThrownBy(() -> controller.create(new OrderController.NewOrder(103, 1, "адрес"), "test-8"))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        error -> assertThat(error.getStatusCode().value()).isEqualTo(409));
        verifyNoInteractions(store);
    }
}
