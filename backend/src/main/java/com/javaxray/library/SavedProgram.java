package com.javaxray.library;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Lob;
import jakarta.persistence.Table;
import java.time.Instant;

/** Module 4: a program the user chose to keep. */
@Entity
@Table(name = "saved_program")
public class SavedProgram {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 120)
    private String title;

    @Lob
    @Column(nullable = false, length = 20000)
    private String source;

    @Column(nullable = false)
    private Instant updatedAt;

    protected SavedProgram() {
    }

    public SavedProgram(String title, String source) {
        update(title, source);
    }

    public final void update(String title, String source) {
        this.title = title;
        this.source = source;
        this.updatedAt = Instant.now();
    }

    public Long getId() {
        return id;
    }

    public String getTitle() {
        return title;
    }

    public String getSource() {
        return source;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
