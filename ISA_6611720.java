import java.util.*;
import java.io.*;

public class ISA_6611720 {

    // ─── Utility helpers ────────────────────────────────────────────────────

    static int toU32(long x) {
        return (int)(x & 0xFFFFFFFFL);
    }

    static int toS32(long x) {
        long v = x & 0xFFFFFFFFL;
        return (v < 0x80000000L) ? (int) v : (int)(v - 0x100000000L);
    }

    static int[] mul64(int a, int b) {
        long prod = (long) a * (long) b;
        long prodU = prod & 0xFFFFFFFFFFFFFFFFL;
        long low  = prodU & 0xFFFFFFFFL;
        long high = (prodU >>> 32) & 0xFFFFFFFFL;
        return new int[]{ toS32(low), toS32(high) };
    }

    // ─── Register ────────────────────────────────────────────────────────────

    static class Register {
        private int value;
        private final String address;

        Register(int value, String address) {
            this.value   = value;
            this.address = address;
        }

        String getAddress() { return address; }
        int    getValue()   { return value; }

        void setValue(long v) { this.value = toS32(v); }

        /** 32-bit binary string (unsigned) */
        String to32BitVal() {
            return String.format("%32s", Integer.toBinaryString(toU32(value))).replace(' ', '0');
        }

        /** 3-bit binary address string */
        String to3BitAddr() {
            Map<String, String> map = new LinkedHashMap<>();
            map.put("r0","000"); map.put("r1","001"); map.put("r2","010"); map.put("r3","011");
            map.put("r4","100"); map.put("r5","101"); map.put("r6","110"); map.put("r7","111");
            return map.getOrDefault(address, "");
        }
    }

    // ─── Instruction ─────────────────────────────────────────────────────────

    static class Instruction {
        final int    pc;
        final String opcode;
        final Register rd;
        final int    clkCycles;
        final String operandText;
        final String encodedWord;
        final int    rdValueAfter;

        Instruction(int pc, String opcode, Register rd, int clkCycles,
                    String operandText, String encodedWord) {
            this.pc           = pc;
            this.opcode       = opcode;
            this.rd           = rd;
            this.clkCycles    = clkCycles;
            this.operandText  = operandText;
            this.encodedWord  = encodedWord;
            this.rdValueAfter = rd.getValue();
        }

        @Override
        public String toString() {
            return String.format("PC[%d] %s %s %s", pc, opcode, rd.getAddress(), operandText);
        }
    }

    // ─── Opcode table ─────────────────────────────────────────────────────────

    static final Map<String, Integer> OPCODES = new LinkedHashMap<>();
    static final Map<String, Integer> CPI     = new LinkedHashMap<>();
    static {
        OPCODES.put("mov", 0); OPCODES.put("add", 1); OPCODES.put("sub", 2);
        OPCODES.put("mul", 3); OPCODES.put("div", 4); OPCODES.put("end", 63);
        CPI.put("mov", 1); CPI.put("add", 1); CPI.put("sub", 1);
        CPI.put("mul", 3); CPI.put("div", 4); CPI.put("end", 1);
    }

    // ─── Encoder ──────────────────────────────────────────────────────────────

    /** Returns a 32-bit instruction word as a formatted binary string. */
    static String encode32(String op, int rd, boolean isImm, long rsOrImm) {
        int opcode  = OPCODES.get(op) & 0x3F;
        int rdBits  = rd & 0x7;
        int iBit    = isImm ? 1 : 0;
        int rsBits  = 0;
        int imm19   = 0;

        if (!isImm) {
            rsBits = (int)(rsOrImm & 0x7);
        } else {
            long imm = rsOrImm;
            if (imm < -(1 << 18) || imm > ((1 << 18) - 1))
                throw new IllegalArgumentException("Immediate out of 19-bit range: " + imm);
            imm19 = (int)(imm & ((1 << 19) - 1));
        }

        long word = ((long) opcode << 26) | ((long) rdBits << 23)
                  | ((long) rsBits << 20) | ((long) iBit << 19) | imm19;
        word &= 0xFFFFFFFFL;
        return String.format("%32s", Long.toBinaryString(word)).replace(' ', '0');
    }

    // ─── Comment / blank-line cleaner ─────────────────────────────────────────

    static String cleanLine(String line) {
        for (String c : new String[]{";", "#", "//"}) {
            int idx = line.indexOf(c);
            if (idx >= 0) line = line.substring(0, idx);
        }
        return line.trim();
    }

    // ─── Main ─────────────────────────────────────────────────────────────────

    public static void main(String[] args) throws IOException {

        Register[] regs = new Register[8];
        for (int i = 0; i < 8; i++) regs[i] = new Register(0, "r" + i);

        List<Instruction> steps = new ArrayList<>();
        int step = 0;

        Iterator<String> lines;
        if (args.length >= 1) {
            // Read from file
            List<String> fileLines = new ArrayList<>();
            try (BufferedReader br = new BufferedReader(new FileReader(args[0]))) {
                String raw;
                while ((raw = br.readLine()) != null) {
                    String cleaned = cleanLine(raw);
                    if (!cleaned.isEmpty()) fileLines.add(cleaned);
                }
            }
            lines = fileLines.iterator();
        } else {
            // Interactive STDIN
            System.out.println("Enter instructions (e.g. mov r1 10). Stop with: end 0 0");
            List<String> stdinLines = new ArrayList<>();
            Scanner sc = new Scanner(System.in);
            while (sc.hasNextLine()) {
                String cleaned = cleanLine(sc.nextLine());
                if (!cleaned.isEmpty()) {
                    stdinLines.add(cleaned);
                    if (cleaned.equals("end") || cleaned.equals("end 0 0")) break;
                }
            }
            lines = stdinLines.iterator();
        }

        while (lines.hasNext()) {
            String line = lines.next();

            // Handle end
            if (line.equals("end") || line.equals("end 0 0")) {
                String encoded = encode32("end", 0, true, 0);
                steps.add(new Instruction(step, "end", regs[0], CPI.get("end"), "0 0", encoded));
                step++;
                break;
            }

            String[] parts = line.split("\\s+");
            if (parts.length != 3) {
                System.err.println("Format error: '" + line + "'. Use: opcode rd operand");
                continue;
            }

            String opcode  = parts[0].toLowerCase();
            String rdTxt   = parts[1].toLowerCase();
            String op2Txt  = parts[2].toLowerCase();

            if (!CPI.containsKey(opcode)) {
                System.err.println("Unknown opcode: " + opcode);
                continue;
            }

            Register rdReg = null;
            for (Register r : regs) if (r.getAddress().equals(rdTxt)) { rdReg = r; break; }
            if (rdReg == null) {
                System.err.println("Bad destination register: " + rdTxt);
                continue;
            }

            boolean  isImm = true;
            long     op2Val = 0;
            Register rsReg  = null;

            try {
                if (op2Txt.startsWith("0x") || op2Txt.startsWith("-0x"))
                    op2Val = Long.decode(op2Txt);
                else
                    op2Val = Long.parseLong(op2Txt);
            } catch (NumberFormatException e) {
                isImm = false;
                for (Register r : regs) if (r.getAddress().equals(op2Txt)) { rsReg = r; break; }
                if (rsReg == null) {
                    System.err.println("Bad operand register: " + op2Txt);
                    continue;
                }
            }

            try {
                switch (opcode) {
                    case "mov": {
                        rdReg.setValue(isImm ? op2Val : rsReg.getValue());
                        break;
                    }
                    case "add": {
                        long val = isImm ? op2Val : rsReg.getValue();
                        rdReg.setValue((long) rdReg.getValue() + val);
                        break;
                    }
                    case "sub": {
                        long val = isImm ? op2Val : rsReg.getValue();
                        rdReg.setValue((long) rdReg.getValue() - val);
                        break;
                    }
                    case "mul": {
                        if (rdReg.getAddress().equals("r7")) {
                            System.err.println("mul: r7 is reserved as HI register. Choose another rd.");
                            continue;
                        }
                        if (!isImm && rsReg.getAddress().equals("r7")) {
                            System.err.println("mul: r7 cannot be used as source register.");
                            continue;
                        }
                        long val = isImm ? op2Val : rsReg.getValue();
                        int[] res = mul64(rdReg.getValue(), (int) val);
                        rdReg.setValue(res[0]);
                        regs[7].setValue(res[1]);
                        break;
                    }
                    case "div": {
                        if (rdReg.getAddress().equals("r7")) {
                            System.err.println("div: r7 is reserved as remainder register. Choose another rd.");
                            continue;
                        }
                        if (!isImm && rsReg.getAddress().equals("r7")) {
                            System.err.println("div: r7 cannot be used as source register.");
                            continue;
                        }
                        long val = isImm ? op2Val : rsReg.getValue();
                        if (val == 0) { System.err.println("Division by zero not allowed"); continue; }
                        long a = rdReg.getValue();
                        long q = (long)(a / (double) val);   // truncate toward 0
                        long r = a - q * val;
                        rdReg.setValue(q);
                        regs[7].setValue(r);
                        break;
                    }
                }

                int rdIndex = Integer.parseInt(rdReg.getAddress().substring(1));
                String encoded;
                if (isImm) {
                    encoded = encode32(opcode, rdIndex, true, toS32(op2Val));
                } else {
                    int rsIndex = Integer.parseInt(rsReg.getAddress().substring(1));
                    encoded = encode32(opcode, rdIndex, false, rsIndex);
                }

                steps.add(new Instruction(step, opcode, rdReg, CPI.get(opcode), op2Txt, encoded));
                step++;

            } catch (Exception ex) {
                System.err.println("Error: " + ex.getMessage());
            }
        }

        // ─── Print results ────────────────────────────────────────────────────
        System.out.printf("%-12s%-22s%-40s%s%n", "PC", "Decoded", "Encoded (32-bit)", "Clock Cycles");
        for (Instruction s : steps) {
            String decoded = s.opcode + " " + s.rd.getAddress() + " " + s.operandText;
            System.out.printf("%-12s%-22s%-40s%d%n",
                    "PC[" + s.pc + "]->", decoded, s.encodedWord, s.clkCycles);
        }

        System.out.println("\nAfter program execution (registers):");
        for (Register r : regs) {
            System.out.printf("%s = %12d  [%s]%n", r.getAddress(), r.getValue(), r.to32BitVal());
        }

        long totalClk = steps.stream().mapToLong(s -> s.clkCycles).sum();
        int  totalIns = steps.size();
        double cpi    = totalIns > 0 ? (double) totalClk / totalIns : 0;

        System.out.printf("%nTotal clock cycles = %d%n", totalClk);
        System.out.printf("Total instructions = %d%n", totalIns);
        System.out.printf("CPI = %d / %d = %.3f%n", totalClk, totalIns, cpi);
    }
}
