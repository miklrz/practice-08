package ru.prksp.practice8.delivery;

public record Delivery(long id, long orderId, String address, Status status, int version) {
    public enum Status {
        CREATED, ACCEPTED, IN_TRANSIT, DELIVERED;

        boolean canAdvanceTo(Status next) {
            return switch (this) {
                case CREATED -> next == ACCEPTED;
                case ACCEPTED -> next == IN_TRANSIT;
                case IN_TRANSIT -> next == DELIVERED;
                case DELIVERED -> false;
            };
        }

        boolean endsStream() {
            return this == DELIVERED;
        }
    }

    Delivery withStatus(Status next) {
        return new Delivery(id, orderId, address, next, version + 1);
    }
}
