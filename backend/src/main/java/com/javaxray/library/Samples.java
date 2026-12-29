package com.javaxray.library;

import java.util.List;

/** The built-in example programs, one per Core Java topic in the project scope. */
public final class Samples {

    private Samples() {
    }

    public record Sample(String id, String title, String concept, String source) {
    }

    public static final List<Sample> ALL = List.of(
            new Sample("variables", "Variables and arithmetic",
                    "Local variables live in the stack frame of main.", """
                    public class Main {
                        public static void main(String[] args) {
                            int a = 7;
                            int b = 3;
                            int sum = a + b;
                            int product = a * b;
                            double average = sum / 2.0;
                            boolean bigger = a > b;
                            System.out.println("Sum = " + sum);
                            System.out.println("Product = " + product);
                            System.out.println("Average = " + average);
                            System.out.println("a > b ? " + bigger);
                        }
                    }
                    """),
            new Sample("if-else", "If-else decision",
                    "Only one branch runs: watch which lines are skipped.", """
                    public class Main {
                        public static void main(String[] args) {
                            int marks = 72;
                            String grade;
                            if (marks >= 90) {
                                grade = "A";
                            } else if (marks >= 60) {
                                grade = "B";
                            } else {
                                grade = "C";
                            }
                            System.out.println("Grade: " + grade);
                        }
                    }
                    """),
            new Sample("for-loop", "For loop",
                    "The loop line runs again and again while i and total change.", """
                    public class Main {
                        public static void main(String[] args) {
                            int total = 0;
                            for (int i = 1; i <= 4; i++) {
                                total = total + i;
                                System.out.println("i = " + i + ", total = " + total);
                            }
                            System.out.println("Final total = " + total);
                        }
                    }
                    """),
            new Sample("while-loop", "While loop",
                    "Counting the digits of a number by dividing it by 10.", """
                    public class Main {
                        public static void main(String[] args) {
                            int number = 4096;
                            int digits = 0;
                            while (number > 0) {
                                number = number / 10;
                                digits++;
                            }
                            System.out.println("Digits: " + digits);
                        }
                    }
                    """),
            new Sample("method-call", "Method calls",
                    "Each call pushes a stack frame; each return removes it.", """
                    public class Main {
                        static int square(int n) {
                            int result = n * n;
                            return result;
                        }

                        static int sumOfSquares(int x, int y) {
                            int first = square(x);
                            int second = square(y);
                            return first + second;
                        }

                        public static void main(String[] args) {
                            int answer = sumOfSquares(3, 4);
                            System.out.println("Answer = " + answer);
                        }
                    }
                    """),
            new Sample("recursion", "Recursion: factorial",
                    "The stack grows with every call and shrinks as the answers come back.", """
                    public class Main {
                        static int factorial(int n) {
                            if (n <= 1) {
                                return 1;
                            }
                            return n * factorial(n - 1);
                        }

                        public static void main(String[] args) {
                            int result = factorial(4);
                            System.out.println("4! = " + result);
                        }
                    }
                    """),
            new Sample("objects", "Objects and references",
                    "new creates an object on the heap. Two variables can point to the same object.", """
                    class Point {
                        int x;
                        int y;

                        Point(int x, int y) {
                            this.x = x;
                            this.y = y;
                        }

                        void move(int dx) {
                            x = x + dx;
                        }
                    }

                    public class Main {
                        public static void main(String[] args) {
                            Point p = new Point(1, 2);
                            Point q = p;
                            q.move(5);
                            System.out.println("p.x = " + p.x);
                            p = new Point(9, 9);
                            System.out.println("q.x = " + q.x + ", p.x = " + p.x);
                        }
                    }
                    """),
            new Sample("arrays", "Arrays",
                    "An array is one object on the heap; the variable only holds a reference to it.", """
                    public class Main {
                        public static void main(String[] args) {
                            int[] marks = {40, 75, 60};
                            int[] copy = marks;
                            copy[0] = 99;
                            int max = marks[0];
                            for (int i = 1; i < marks.length; i++) {
                                if (marks[i] > max) {
                                    max = marks[i];
                                }
                            }
                            System.out.println("Highest = " + max);
                        }
                    }
                    """),
            new Sample("strings", "Strings",
                    "Strings cannot change: every operation makes a new String object.", """
                    public class Main {
                        public static void main(String[] args) {
                            String name = "java";
                            String upper = name.toUpperCase();
                            String greeting = "Hello, " + upper;
                            int length = greeting.length();
                            char first = greeting.charAt(0);
                            boolean same = name.equals("java");
                            System.out.println(greeting);
                            System.out.println(length + " " + first + " " + same);
                        }
                    }
                    """),
            new Sample("static-counter", "Static fields",
                    "A static field belongs to the class: every object shares it.", """
                    class Counter {
                        static int created = 0;
                        int id;

                        Counter() {
                            created++;
                            id = created;
                        }
                    }

                    public class Main {
                        public static void main(String[] args) {
                            Counter first = new Counter();
                            Counter second = new Counter();
                            System.out.println(first.id + " " + second.id);
                            System.out.println("Created: " + Counter.created);
                        }
                    }
                    """),
            new Sample("exception", "Exception and try-catch",
                    "An exception jumps out of the method until a catch block is found.", """
                    public class Main {
                        static int divide(int a, int b) {
                            return a / b;
                        }

                        public static void main(String[] args) {
                            try {
                                int result = divide(10, 0);
                                System.out.println(result);
                            } catch (ArithmeticException e) {
                                System.out.println("Cannot divide: " + e.getMessage());
                            }
                            System.out.println("Program continues");
                        }
                    }
                    """));
}
