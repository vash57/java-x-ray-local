package com.javaxray.library;

import java.util.List;

/** The built-in example programs, one per Core Java topic in the project scope, then some whose ids start with "cx-" that show common complexity classes. */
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
                    """),
            new Sample("cx-linear-search", "Complexity: linear search, O(n)",
                    "One loop over the data: the work grows in step with the number of items.", """
                    public class Main {
                        static int find(int[] data, int target) {
                            for (int i = 0; i < data.length; i++) {
                                if (data[i] == target) {
                                    return i;
                                }
                            }
                            return -1;
                        }

                        public static void main(String[] args) {
                            int[] data = {7, 3, 9, 4, 6};
                            System.out.println("Found at index " + find(data, 4));
                        }
                    }
                    """),
            new Sample("cx-binary-search", "Complexity: binary search, O(log n)",
                    "Each round throws away half of the range that is left.", """
                    public class Main {
                        static int find(int[] sorted, int target) {
                            int low = 0;
                            int high = sorted.length - 1;
                            while (low <= high) {
                                int mid = (low + high) / 2;
                                if (sorted[mid] == target) {
                                    return mid;
                                }
                                if (sorted[mid] < target) {
                                    low = mid + 1;
                                } else {
                                    high = mid - 1;
                                }
                            }
                            return -1;
                        }

                        public static void main(String[] args) {
                            int[] sorted = {2, 5, 8, 12, 16, 23, 38};
                            System.out.println("Found at index " + find(sorted, 23));
                        }
                    }
                    """),
            new Sample("cx-halving", "Complexity: halving loop, O(log n)",
                    "Dividing the counter each round reaches the end very quickly.", """
                    public class Main {
                        public static void main(String[] args) {
                            int n = 64;
                            int rounds = 0;
                            while (n > 1) {
                                n = n / 2;
                                rounds++;
                            }
                            System.out.println("Rounds: " + rounds);
                        }
                    }
                    """),
            new Sample("cx-bubble-sort", "Complexity: bubble sort, O(n²)",
                    "A loop inside a loop: the rounds multiply.", """
                    public class Main {
                        public static void main(String[] args) {
                            int[] data = {5, 2, 9, 1};
                            int n = data.length;
                            for (int i = 0; i < n - 1; i++) {
                                for (int j = 0; j < n - 1 - i; j++) {
                                    if (data[j] > data[j + 1]) {
                                        int temp = data[j];
                                        data[j] = data[j + 1];
                                        data[j + 1] = temp;
                                    }
                                }
                            }
                            System.out.println("Smallest: " + data[0] + ", largest: " + data[n - 1]);
                        }
                    }
                    """),
            new Sample("cx-fibonacci", "Complexity: recursive Fibonacci, O(2ⁿ)",
                    "Two recursive calls per call: the number of calls doubles at every level.", """
                    public class Main {
                        static int fib(int n) {
                            if (n < 2) {
                                return n;
                            }
                            return fib(n - 1) + fib(n - 2);
                        }

                        public static void main(String[] args) {
                            System.out.println("fib(5) = " + fib(5));
                        }
                    }
                    """),
            new Sample("cx-merge-sort", "Complexity: merge sort, O(n log n)",
                    "Split in halves, sort each half, then merge: log n levels of n work each.", """
                    public class Main {
                        static void sort(int[] data, int low, int high) {
                            if (low >= high) {
                                return;
                            }
                            int mid = (low + high) / 2;
                            sort(data, low, mid);
                            sort(data, mid + 1, high);
                            merge(data, low, mid, high);
                        }

                        static void merge(int[] data, int low, int mid, int high) {
                            int[] merged = new int[high - low + 1];
                            int left = low;
                            int right = mid + 1;
                            for (int k = 0; k < merged.length; k++) {
                                if (right > high || (left <= mid && data[left] <= data[right])) {
                                    merged[k] = data[left];
                                    left++;
                                } else {
                                    merged[k] = data[right];
                                    right++;
                                }
                            }
                            for (int k = 0; k < merged.length; k++) {
                                data[low + k] = merged[k];
                            }
                        }

                        public static void main(String[] args) {
                            int[] data = {6, 2, 8, 3};
                            sort(data, 0, data.length - 1);
                            System.out.println("First: " + data[0] + ", last: " + data[3]);
                        }
                    }
                    """),
            new Sample("cx-list-growth", "Complexity: a list that grows, O(n) space",
                    "Extra memory that grows with the input is auxiliary space.", """
                    import java.util.ArrayList;

                    public class Main {
                        public static void main(String[] args) {
                            int n = 4;
                            ArrayList<Integer> squares = new ArrayList<>();
                            for (int i = 1; i <= n; i++) {
                                squares.add(i * i);
                            }
                            System.out.println("Squares: " + squares);
                        }
                    }
                    """));
}
