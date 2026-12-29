package com.javaxray.library;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ExecutionRecordRepository extends JpaRepository<ExecutionRecord, Long> {
    List<ExecutionRecord> findTop50ByOrderByRanAtDesc();
}
