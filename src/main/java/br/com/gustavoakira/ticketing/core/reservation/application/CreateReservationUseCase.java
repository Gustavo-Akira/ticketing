package br.com.gustavoakira.ticketing.core.reservation.application;

import br.com.gustavoakira.ticketing.core.event.domain.EventStatus;
import br.com.gustavoakira.ticketing.core.event.domain.Seat;
import br.com.gustavoakira.ticketing.core.event.domain.SeatStatus;
import br.com.gustavoakira.ticketing.core.event.port.EventRepository;
import br.com.gustavoakira.ticketing.core.event.port.SeatRepository;
import br.com.gustavoakira.ticketing.core.reservation.domain.Reservation;
import br.com.gustavoakira.ticketing.core.reservation.domain.ReservedSeat;
import br.com.gustavoakira.ticketing.core.reservation.port.ReservationRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;

@Service
public class CreateReservationUseCase {
    private final SeatRepository seatRepository;
    private final ReservationRepository reservationRepository;
    private final EventRepository eventRepository;
    public CreateReservationUseCase(SeatRepository seatRepository, ReservationRepository reservationRepository, EventRepository eventRepository) {
        this.seatRepository = seatRepository;
        this.reservationRepository = reservationRepository;
        this.eventRepository = eventRepository;
    }
    @Transactional(rollbackFor = Exception.class)
    public Reservation createReservation(CreateReservationCommand reservationCommand){

        if(eventRepository.findById(reservationCommand.eventId()).orElseThrow(()-> new EventNotFoundException("Event" + reservationCommand.eventId() + " not found")).getStatus() != EventStatus.AVAILABLE){
            throw new EventNotAvailableException("Event "+reservationCommand.eventId()+" is not available");
        }
        var seats = seatRepository.findAllByIds(reservationCommand.seatIds());

        boolean hasMoreThanOneCurrency = seats.stream().map(Seat::getCurrency).distinct().limit(2).count() > 1;
        if (hasMoreThanOneCurrency) {
            throw new EventNotAvailableException(
                    "A reservation cannot contain seats with different currencies"
            );
        }
        var reservedSeats =seats.stream().map(seat-> new ReservedSeat(seat.getId(), seat.getPrice(), seat.getCurrency())).toList();
        if(reservationCommand.seatIds().size() != seats.size()){
            throw new SeatUnavailableException(
                    "All seats not found"
            );
        }
        int modified = seatRepository.updateSeatsStatusWithExpectedStatus(reservationCommand.seatIds(), reservationCommand.eventId(),SeatStatus.RESERVED, SeatStatus.AVAILABLE);
        if(modified != reservationCommand.seatIds().size()){
            throw new SeatUnavailableException("Cannot create reservation one of seats is already taken");
        }

        Reservation reservation = new Reservation(reservationCommand.eventId(),reservationCommand.customerId(),reservedSeats, Instant.now());
        return reservationRepository.createReservation(reservation);
    }
}
