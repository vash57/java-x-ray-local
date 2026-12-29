package com.javaxray.complexity;

import org.springframework.stereotype.Service;

/** Estimates the time and space complexity of a program from its source code. Nothing is executed. */
@Service
public class ComplexityService {

    public Complexity.Report analyse(String source) {
        return new Analyser(source).run();
    }
}
