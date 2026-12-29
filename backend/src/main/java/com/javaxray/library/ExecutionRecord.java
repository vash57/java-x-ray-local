package com.javaxray.library;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Lob;
import jakarta.persistence.Table;
import java.time.Instant;

/** Module 4: one line of execution history. The source is kept so that the run can be repeated. */
@Entity
@Table(name = "execution_record")
public class ExecutionRecord {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 120)
    private String title;

    @Lob
    @Column(nullable = false, length = 20000)
    private String source;

    @Column(nullable = false, length = 20)
    private String status;

    @Column(nullable = false)
    private int stepCount;

    @Column(nullable = false)
    private long durationMs;

    @Column(nullable = false, length = 500)
    private String outputPreview;

    @Column(nullable = false)
    private Instant ranAt;

    /** Quiz mode score for this run; both are null when no question was answered. */
    private Integer quizRight;

    private Integer quizAsked;

    protected ExecutionRecord() {
    }

    public ExecutionRecord(String title, String source, String status, int stepCount, long durationMs,
                           String outputPreview) {
        this.title = title;
        this.source = source;
        this.status = status;
        this.stepCount = stepCount;
        this.durationMs = durationMs;
        this.outputPreview = outputPreview;
        this.ranAt = Instant.now();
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

    public String getStatus() {
        return status;
    }

    public int getStepCount() {
        return stepCount;
    }

    public long getDurationMs() {
        return durationMs;
    }

    public String getOutputPreview() {
        return outputPreview;
    }

    public Instant getRanAt() {
        return ranAt;
    }

    public Integer getQuizRight() {
        return quizRight;
    }

    public Integer getQuizAsked() {
        return quizAsked;
    }

    public void setQuizScore(int right, int asked) {
        this.quizRight = right;
        this.quizAsked = asked;
    }
}
