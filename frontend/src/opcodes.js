// Plain-English meaning of the bytecode instructions that small programs use.
const TYPES = { i: 'int', l: 'long', f: 'float', d: 'double', a: 'reference', b: 'byte', c: 'char', s: 'short' };
const COMPARE = { eq: 'equal', ne: 'not equal', lt: 'less than', ge: 'greater than or equal', gt: 'greater than', le: 'less than or equal' };
const MATH = { add: 'adds them', sub: 'subtracts the top one from the one below', mul: 'multiplies them', div: 'divides the lower one by the top one', rem: 'takes the remainder of dividing them' };

const RULES = [
  [/^(?:iconst_|bipush |sipush )(m1|-?\d+)/, (m) => `Pushes the constant ${m[1] === 'm1' ? -1 : m[1]} onto the operand stack.`],
  [/^[lfd]const_(\d)/, (m) => `Pushes the constant ${m[1]} onto the operand stack.`],
  [/^aconst_null/, () => 'Pushes null onto the operand stack.'],
  [/^ldc/, () => 'Pushes a constant (a number or a String) from the class constant pool onto the operand stack.'],
  [/^([ilfda])load[_ ](\d+)/, (m) => `Copies local variable slot ${m[2]} (${TYPES[m[1]]}) onto the operand stack.`],
  [/^([ilfda])store[_ ](\d+)/, (m) => `Pops the top of the operand stack and saves it in local variable slot ${m[2]} (${TYPES[m[1]]}).`],
  [/^([ilfdabcs])aload/, (m) => `Pops an array and an index, then pushes that ${TYPES[m[1]]} element.`],
  [/^([ilfdabcs])astore/, (m) => `Pops an array, an index and a value, and stores the ${TYPES[m[1]]} value in that element.`],
  [/^iinc (\d+), (-?\d+)/, (m) => `Adds ${m[2]} directly to the int in local variable slot ${m[1]}.`],
  [/^[ilfd](add|sub|mul|div|rem)/, (m) => `Pops two numbers, ${MATH[m[1]]}, and pushes the result.`],
  [/^[ilfd]neg/, () => 'Pops a number and pushes its negative.'],
  [/^([ilfd])2([ilfdbcs])/, (m) => `Converts the top value from ${TYPES[m[1]]} to ${TYPES[m[2]]}.`],
  [/^if_icmp(\w\w) (\d+)/, (m) => `Pops two ints. If the first is ${COMPARE[m[1]]} to the second, jumps to instruction ${m[2]}; otherwise goes on.`],
  [/^if_acmp(\w\w) (\d+)/, (m) => `Pops two references. If they are ${COMPARE[m[1]]}, jumps to instruction ${m[2]}.`],
  [/^if(non)?null (\d+)/, (m) => `Pops a reference. If it is ${m[1] ? 'not ' : ''}null, jumps to instruction ${m[2]}.`],
  [/^if(\w\w) (\d+)/, (m) => `Pops an int. If it is ${COMPARE[m[1]]} to 0, jumps to instruction ${m[2]}; otherwise goes on.`],
  [/^goto (\d+)/, (m) => `Jumps to instruction ${m[1]}. Loops use this to go back to their condition.`],
  [/^(table|lookup)switch/, () => 'Pops an int and jumps to the matching case of a switch.'],
  [/^[ld]cmp|^[fd]cmp[lg]/, () => 'Pops two numbers and pushes -1, 0 or 1 to say which is bigger.'],
  [/^invokestatic/, () => 'Calls a static method. The arguments are popped and a new stack frame is pushed.'],
  [/^invokevirtual/, () => 'Calls a method on an object. The object and the arguments are popped and a new stack frame is pushed.'],
  [/^invokespecial/, () => 'Calls a constructor (or a private or super method) on an object.'],
  [/^invokeinterface/, () => 'Calls a method through an interface.'],
  [/^invokedynamic/, () => 'Calls code that the JVM links at run time. Java uses this for String + and for lambdas.'],
  [/^new /, () => 'Reserves memory for a new object on the heap and pushes a reference to it. The constructor has not run yet.'],
  [/^newarray|^anewarray|^multianewarray/, () => 'Pops a length, creates a new array on the heap and pushes a reference to it.'],
  [/^arraylength/, () => 'Pops an array and pushes its length.'],
  [/^dup/, () => 'Duplicates the top of the operand stack.'],
  [/^pop/, () => 'Throws away the top of the operand stack.'],
  [/^getstatic/, () => 'Pushes the value of a static field of a class.'],
  [/^putstatic/, () => 'Pops a value and stores it in a static field of a class.'],
  [/^getfield/, () => 'Pops an object and pushes the value of one of its fields.'],
  [/^putfield/, () => 'Pops an object and a value, and stores the value in a field of the object.'],
  [/^([ilfda])return/, (m) => `Pops the ${TYPES[m[1]]} result, removes this stack frame and hands the result to the caller.`],
  [/^return/, () => 'Removes this stack frame and goes back to the caller. Nothing is returned.'],
  [/^athrow/, () => 'Pops an exception object and throws it.'],
  [/^checkcast/, () => 'Checks that the object on top is of the given type (a cast).'],
  [/^instanceof/, () => 'Pops an object and pushes 1 if it is of the given type, otherwise 0.'],
  [/^[il](and|or|xor|shl|shr|ushr)/, () => 'Pops two numbers, combines their bits, and pushes the result.'],
  [/^nop/, () => 'Does nothing.'],
];

export function explain(instruction) {
  for (const [pattern, text] of RULES) {
    const match = instruction.match(pattern);
    if (match) {
      return text(match);
    }
  }
  return '';
}
