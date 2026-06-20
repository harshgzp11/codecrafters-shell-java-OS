
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.Arrays;

public class Main {

    public static void main(String[] args) throws Exception {
        BufferedReader reader = new BufferedReader(new InputStreamReader(System.in));

        while (true) {
            System.out.print("$ ");
            String line = reader.readLine();
            if (line == null) {
                break;
            }

            String command = line.trim();
            if (command.isEmpty()) {
                continue;
            }

            String[] parts = command.split("\\s+");
            if (parts[0].equals("exit")) {
                break;
            }

            if (parts[0].equals("type")) {
                if (parts.length > 1) {
                    String target = parts[1];
                    if (target.equals("echo") || target.equals("exit") || target.equals("type")) {
                        System.out.println(target + " is a shell builtin");
                    } else {
                        System.out.println(target + ": not found");
                    }
                } else {
                    System.out.println("type: not found");
                }
                continue;
            }

            if (parts[0].equals("echo")) {
                if (parts.length > 1) {
                    System.out.println(String.join(" ", Arrays.copyOfRange(parts, 1, parts.length)));
                } else {
                    System.out.println();
                }
                continue;
            }

            System.out.println(command + ": command not found");
        }
    }
}
