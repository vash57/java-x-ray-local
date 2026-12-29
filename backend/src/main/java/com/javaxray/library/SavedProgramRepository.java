package com.javaxray.library;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SavedProgramRepository extends JpaRepository<SavedProgram, Long> {
    List<SavedProgram> findAllByOrderByUpdatedAtDesc();
}
