package br.com.gustavoakira.ticketing.core.reservation.application;

public class ReservationInvalidException extends RuntimeException {
    public ReservationInvalidException(String message) {
        super(message);
    }
}
