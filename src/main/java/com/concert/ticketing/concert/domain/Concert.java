package com.concert.ticketing.concert.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDateTime;

@Entity
@Table(name = "concert")
public class Concert {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String title;

    @Column(nullable = false)
    private String venue;

    @Column(name = "starts_at", nullable = false)
    private LocalDateTime startsAt;

    @Column(name = "open_at", nullable = false)
    private LocalDateTime openAt;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    protected Concert() {
    }

    public Concert(String title, String venue, LocalDateTime startsAt, LocalDateTime openAt, LocalDateTime createdAt) {
        this.title = title;
        this.venue = venue;
        this.startsAt = startsAt;
        this.openAt = openAt;
        this.createdAt = createdAt;
    }

    public void changeTitle(String title) {
        this.title = title;
    }

    public Long getId() {
        return id;
    }

    public String getTitle() {
        return title;
    }

    public String getVenue() {
        return venue;
    }

    public LocalDateTime getStartsAt() {
        return startsAt;
    }

    public LocalDateTime getOpenAt() {
        return openAt;
    }
}
