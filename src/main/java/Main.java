
import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.io.PrintStream;
import java.util.Arrays;

public class Main {

    private static java.util.List<Job> jobs = new java.util.ArrayList<>();

    private static int getNextJobId() {
        if (jobs.isEmpty()) {
            return 1;
        }
        int maxId = 0;
        for (Job job : jobs) {
            if (job.id > maxId) {
                maxId = job.id;
            }
        }
        return maxId + 1;
    }

    private static void executeBuiltinForPipeline(String[] parts, File currentDirectory, java.io.InputStream in, java.io.OutputStream out, java.io.OutputStream err) throws Exception {
        PrintStream outPs = new PrintStream(out, true);
        PrintStream errPs = new PrintStream(err, true);
        try {
            if (parts[0].equals("echo")) {
                if (parts.length > 1) {
                    outPs.println(String.join(" ", Arrays.copyOfRange(parts, 1, parts.length)));
                } else {
                    outPs.println();
                }
                outPs.flush();
                return;
            }

            if (parts[0].equals("type")) {
                if (parts.length > 1) {
                    String target = parts[1];
                    if (isBuiltin(target)) {
                        outPs.println(target + " is a shell builtin");
                    } else {
                        String executablePath = findExecutableInPath(target);
                        if (executablePath != null) {
                            outPs.println(target + " is " + executablePath);
                        } else {
                            outPs.println(target + ": not found");
                        }
                    }
                } else {
                    outPs.println("type: not found");
                }
                outPs.flush();
                return;
            }

            if (parts[0].equals("pwd")) {
                outPs.println(currentDirectory.getCanonicalPath());
                outPs.flush();
                return;
            }

            if (parts[0].equals("jobs")) {
                // print jobs to provided stream
                updateCompletedJobStatuses();
                int total = jobs.size();
                for (int i = 0; i < total; i++) {
                    outPs.println(formatJobLine(jobs.get(i), i, total));
                }
                outPs.flush();
                return;
            }

            if (parts[0].equals("cd")) {
                if (parts.length > 1) {
                    String target = parts[1];
                    File dir;
                    if (target.equals("~")) {
                        String home = System.getenv("HOME");
                        dir = home != null ? new File(home) : new File("~");
                    } else {
                        dir = new File(target);
                        if (!dir.isAbsolute()) {
                            dir = new File(currentDirectory, target);
                        }
                    }
                    if (dir.exists() && dir.isDirectory()) {
                        // change currentDirectory only local to caller
                    } else {
                        errPs.println("cd: " + target + ": No such file or directory");
                    }
                } else {
                    errPs.println("cd: missing operand");
                }
                errPs.flush();
                return;
            }

            if (parts[0].equals("exit")) {
                // nothing to do in pipeline
                return;
            }

            // default: if builtin not recognized here, do nothing
        } finally {
            outPs.flush();
            errPs.flush();
            if (out != System.out) {
                try {
                    out.close();
                } catch (Exception ignored) {
                }
            }
            if (err != System.err) {
                try {
                    err.close();
                } catch (Exception ignored) {
                }
            }
        }
    }

    private static boolean isBuiltin(String command) {
        return command.equals("echo") || command.equals("exit") || command.equals("type") || command.equals("pwd") || command.equals("cd") || command.equals("jobs");
    }

    private static String findExecutableInPath(String command) {
        String pathEnv = System.getenv("PATH");
        if (pathEnv == null) {
            return null;
        }

        String[] dirs = pathEnv.split(File.pathSeparator);
        for (String dir : dirs) {
            if (dir.isEmpty()) {
                dir = ".";
            }
            File file = new File(dir, command);
            if (file.exists() && file.canExecute()) {
                return file.getAbsolutePath();
            }
        }
        return null;
    }

    private static String[] parseCommand(String line) {
        boolean inSingleQuote = false;
        boolean inDoubleQuote = false;
        boolean escaped = false;
        StringBuilder token = new StringBuilder();
        java.util.List<String> parts = new java.util.ArrayList<>();

        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);

            if (escaped) {
                token.append(c);
                escaped = false;
                continue;
            }

            if (!inSingleQuote && !inDoubleQuote && c == '\\') {
                escaped = true;
                continue;
            }

            if (inDoubleQuote && c == '\\') {
                if (i + 1 < line.length()) {
                    char next = line.charAt(i + 1);
                    if (next == '"' || next == '\\') {
                        token.append(next);
                        i++;
                        continue;
                    }
                }
                token.append('\\');
                continue;
            }

            if (c == '\'' && !inDoubleQuote) {
                inSingleQuote = !inSingleQuote;
                continue;
            }
            if (c == '"' && !inSingleQuote) {
                inDoubleQuote = !inDoubleQuote;
                continue;
            }

            if (!inSingleQuote && !inDoubleQuote && Character.isWhitespace(c)) {
                if (token.length() > 0) {
                    parts.add(token.toString());
                    token.setLength(0);
                }
                continue;
            }

            token.append(c);
        }

        if (escaped) {
            token.append('\\');
        }

        if (token.length() > 0) {
            parts.add(token.toString());
        }

        return parts.toArray(String[]::new);
    }

    private static class ParsedCommand {

        String[] parts;
        File outputFile;
        File errorFile;
        boolean appendOutput;
        boolean appendError;
        boolean background;

        ParsedCommand(String[] parts, File outputFile, File errorFile, boolean appendOutput, boolean appendError, boolean background) {
            this.parts = parts;
            this.outputFile = outputFile;
            this.errorFile = errorFile;
            this.appendOutput = appendOutput;
            this.appendError = appendError;
            this.background = background;
        }
    }

    private static class Job {

        int id;
        long pid;
        Process process;
        String command;
        String status;

        Job(int id, long pid, Process process, String command, String status) {
            this.id = id;
            this.pid = pid;
            this.process = process;
            this.command = command;
            this.status = status;
        }
    }

    private static PrintStream openOutput(File outputFile, boolean append) throws java.io.FileNotFoundException {
        if (outputFile == null) {
            return System.out;
        }
        return new PrintStream(new java.io.FileOutputStream(outputFile, append));
    }

    private static PrintStream openError(File errorFile, boolean append) throws java.io.IOException {
        if (errorFile == null) {
            return System.err;
        }
        return new PrintStream(new java.io.FileOutputStream(errorFile, append));
    }

    private static ParsedCommand parseRedirection(String[] parts, File currentDirectory) {
        java.util.List<String> filtered = new java.util.ArrayList<>();
        File outputFile = null;
        File errorFile = null;
        boolean appendOutput = false;
        boolean appendError = false;

        for (int i = 0; i < parts.length; i++) {
            String token = parts[i];
            String filename = null;
            boolean isError = false;

            if (token.equals(">") || token.equals("1>")) {
                if (i + 1 < parts.length) {
                    filename = parts[++i];
                }
            } else if (token.equals(">>") || token.equals("1>>")) {
                if (i + 1 < parts.length) {
                    filename = parts[++i];
                    appendOutput = true;
                }
            } else if (token.equals("2>>")) {
                if (i + 1 < parts.length) {
                    filename = parts[++i];
                    isError = true;
                    appendError = true;
                }
            } else if (token.equals("2>")) {
                if (i + 1 < parts.length) {
                    filename = parts[++i];
                    isError = true;
                }
            } else if (token.startsWith("1>>") && token.length() > 3) {
                filename = token.substring(3);
                appendOutput = true;
            } else if (token.startsWith(">>") && token.length() > 2) {
                filename = token.substring(2);
                appendOutput = true;
            } else if (token.startsWith("2>>") && token.length() > 3) {
                filename = token.substring(3);
                isError = true;
                appendError = true;
            } else if (token.startsWith("1>") && token.length() > 2) {
                filename = token.substring(2);
            } else if (token.startsWith("2>") && token.length() > 2) {
                filename = token.substring(2);
                isError = true;
            } else if (token.startsWith(">") && token.length() > 1) {
                filename = token.substring(1);
            }

            if (filename != null) {
                File file = new File(filename);
                if (!file.isAbsolute()) {
                    file = new File(currentDirectory, filename);
                }
                if (isError) {
                    errorFile = file;
                } else {
                    outputFile = file;
                }
                continue;
            }

            filtered.add(token);
        }

        return new ParsedCommand(filtered.toArray(String[]::new), outputFile, errorFile, appendOutput, appendError, false);
    }

    private static void updateCompletedJobStatuses() {
        for (Job job : jobs) {
            if (job.process.isAlive()) {
                continue;
            }
            if (!"Done".equals(job.status)) {
                try {
                    job.process.waitFor();
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                }
                job.status = "Done";
            }
        }
    }

    private static String formatJobLine(Job job, int index, int total) {
        String marker;
        if (index == total - 1) {
            marker = "+";
        } else if (index == total - 2) {
            marker = "-";
        } else {
            marker = " ";
        }
        String statusField = String.format("%-24s", job.status);
        String commandText = job.command;
        if (job.process.isAlive()) {
            commandText += " &";
        }
        return "[" + job.id + "]" + marker + "  " + statusField + commandText;
    }

    private static void reapCompletedJobs(PrintStream out) {
        updateCompletedJobStatuses();
        java.util.List<Job> completedJobs = new java.util.ArrayList<>();
        int total = jobs.size();
        for (int i = 0; i < total; i++) {
            Job job = jobs.get(i);
            if ("Done".equals(job.status)) {
                out.println(formatJobLine(job, i, total));
                completedJobs.add(job);
            }
        }
        jobs.removeAll(completedJobs);
    }

    private static void removeCompletedJobs() {
        jobs.removeIf(job -> "Done".equals(job.status));
    }

    private static void printAllJobs(PrintStream out) {
        updateCompletedJobStatuses();
        int total = jobs.size();
        for (int i = 0; i < total; i++) {
            out.println(formatJobLine(jobs.get(i), i, total));
        }
    }

    private static java.util.List<String[]> splitPipeline(String[] parts) {
        java.util.List<String[]> commands = new java.util.ArrayList<>();
        java.util.List<String> current = new java.util.ArrayList<>();
        for (String token : parts) {
            if ("|".equals(token)) {
                if (!current.isEmpty()) {
                    commands.add(current.toArray(String[]::new));
                    current.clear();
                }
            } else {
                current.add(token);
            }
        }
        if (!current.isEmpty()) {
            commands.add(current.toArray(String[]::new));
        }
        return commands;
    }

    private static void runPipeline(String[] leftParts, String[] rightParts, File currentDirectory, File outputFile, File errorFile, boolean appendOutput, boolean appendError, boolean background, String originalCommand) throws Exception {
        boolean leftBuiltin = isBuiltin(leftParts[0]);
        boolean rightBuiltin = isBuiltin(rightParts[0]);

        String leftExecutable = null;
        String rightExecutable = null;
        if (!leftBuiltin) {
            leftExecutable = findExecutableInPath(leftParts[0]);
            if (leftExecutable == null) {
                System.out.println(leftParts[0] + ": command not found");
                return;
            }
            leftParts[0] = leftExecutable;
        }
        if (!rightBuiltin) {
            rightExecutable = findExecutableInPath(rightParts[0]);
            if (rightExecutable == null) {
                System.out.println(rightParts[0] + ": command not found");
                return;
            }
            rightParts[0] = rightExecutable;
        }

        ProcessBuilder leftBuilder = null;
        ProcessBuilder rightBuilder = null;
        if (!leftBuiltin) {
            leftBuilder = new ProcessBuilder(leftParts);
            leftBuilder.directory(currentDirectory);
        }
        if (!rightBuiltin) {
            rightBuilder = new ProcessBuilder(rightParts);
            rightBuilder.directory(currentDirectory);
        }

        if (errorFile != null) {
            if (!leftBuiltin) {
                if (appendError) {
                    leftBuilder.redirectError(ProcessBuilder.Redirect.appendTo(errorFile));
                } else {
                    leftBuilder.redirectError(ProcessBuilder.Redirect.to(errorFile));
                }
            }
            if (!rightBuiltin) {
                if (appendError) {
                    rightBuilder.redirectError(ProcessBuilder.Redirect.appendTo(errorFile));
                } else {
                    rightBuilder.redirectError(ProcessBuilder.Redirect.to(errorFile));
                }
            }
        } else {
            if (!leftBuiltin) {
                leftBuilder.redirectError(ProcessBuilder.Redirect.INHERIT);
            }
            if (!rightBuiltin) {
                rightBuilder.redirectError(ProcessBuilder.Redirect.INHERIT);
            }
        }

        if (!leftBuiltin) {
            leftBuilder.redirectInput(ProcessBuilder.Redirect.INHERIT);
            leftBuilder.redirectOutput(ProcessBuilder.Redirect.PIPE);
        }
        if (!rightBuiltin) {
            rightBuilder.redirectInput(ProcessBuilder.Redirect.PIPE);
        }
        if (!rightBuiltin) {
            if (outputFile != null) {
                if (appendOutput) {
                    rightBuilder.redirectOutput(ProcessBuilder.Redirect.appendTo(outputFile));
                } else {
                    rightBuilder.redirectOutput(ProcessBuilder.Redirect.to(outputFile));
                }
            } else {
                rightBuilder.redirectOutput(ProcessBuilder.Redirect.PIPE);
            }
        }

        Process rightProcess = null;
        Process leftProcess = null;

        Thread pump = null;
        Thread rightOutputPump = null;

        // Helper to obtain output stream for final output (either file or System.out)
        final java.io.OutputStream finalOut = (outputFile != null) ? new java.io.FileOutputStream(outputFile, appendOutput) : System.out;
        final java.io.OutputStream finalErr = (errorFile != null) ? new java.io.FileOutputStream(errorFile, appendError) : System.err;

        // CASES: builtin/external combinations
        if (leftBuiltin && rightBuiltin) {
            // connect two builtins with piped streams
            java.io.PipedOutputStream pos = new java.io.PipedOutputStream();
            java.io.PipedInputStream pin = new java.io.PipedInputStream(pos);

            Thread leftThread = new Thread(() -> {
                try {
                    executeBuiltinForPipeline(leftParts, currentDirectory, System.in, pos, finalErr);
                } catch (Exception e) {
                } finally {
                    try {
                        pos.close();
                    } catch (Exception ignored) {
                    }
                }
            });
            Thread rightThread = new Thread(() -> {
                try {
                    executeBuiltinForPipeline(rightParts, currentDirectory, pin, finalOut, finalErr);
                } catch (Exception e) {
                } finally {
                    try {
                        pin.close();
                    } catch (Exception ignored) {
                    }
                }
            });
            leftThread.start();
            rightThread.start();
            leftThread.join(2000);
            rightThread.join(2000);
            return;
        }

        if (leftBuiltin && !rightBuiltin) {
            // start right external, run left builtin writing to right's stdin
            if (errorFile != null) {
                if (appendError) {
                    leftBuilder = null; // not used
                }
            }
            final Process rp = rightBuilder.start();
            Thread leftThread = new Thread(() -> {
                try {
                    executeBuiltinForPipeline(leftParts, currentDirectory, System.in, rp.getOutputStream(), finalErr);
                } catch (Exception e) {
                } finally {
                    try {
                        rp.getOutputStream().close();
                    } catch (Exception ignored) {
                    }
                }
            });
            leftThread.start();
            if (outputFile == null) {
                rightOutputPump = new Thread(() -> {
                    try (java.io.InputStream in = rp.getInputStream()) {
                        java.io.OutputStream out = finalOut;
                        byte[] buffer = new byte[8192];
                        int len;
                        while ((len = in.read(buffer)) != -1) {
                            out.write(buffer, 0, len);
                            out.flush();
                        }
                    } catch (java.io.IOException ignored) {
                    }
                });
                rightOutputPump.start();
            }
            // wait for right process
            rp.waitFor();
            try {
                leftThread.join(2000);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
            if (leftThread.isAlive()) {
                leftThread.interrupt();
            }
            if (rightOutputPump != null) {
                try {
                    rightOutputPump.join(2000);
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                }
            }
            return;
        }
        if (!leftBuiltin && rightBuiltin) {
            // start left external, run right builtin reading from left's stdout
            final Process lp = leftBuilder.start();
            Thread rightThread = new Thread(() -> {
                try {
                    executeBuiltinForPipeline(rightParts, currentDirectory, lp.getInputStream(), finalOut, finalErr);
                } catch (Exception e) {
                }
            });
            rightThread.start();
            lp.waitFor();
            try {
                rightThread.join(2000);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
            if (rightThread.isAlive()) {
                rightThread.interrupt();
            }
            if (lp.isAlive()) {
                lp.destroy();
                if (!lp.waitFor(500, java.util.concurrent.TimeUnit.MILLISECONDS)) {
                    lp.destroyForcibly().waitFor();
                }
            }
            return;
        }

        // both external
        final Process rp = rightBuilder.start();
        final Process lp = leftBuilder.start();
        // set canonical process refs for later cleanup
        rightProcess = rp;
        leftProcess = lp;

        pump = new Thread(() -> {
            try (java.io.InputStream in = lp.getInputStream(); java.io.OutputStream out = rp.getOutputStream()) {
                byte[] buffer = new byte[8192];
                int len;
                while ((len = in.read(buffer)) != -1) {
                    out.write(buffer, 0, len);
                    out.flush();
                }
            } catch (java.io.IOException ignored) {
            }
        });
        pump.start();

        if (outputFile == null) {
            rightOutputPump = new Thread(() -> {
                try (java.io.InputStream in = rp.getInputStream()) {
                    java.io.OutputStream out = finalOut;
                    byte[] buffer = new byte[8192];
                    int len;
                    while ((len = in.read(buffer)) != -1) {
                        out.write(buffer, 0, len);
                        out.flush();
                    }
                } catch (java.io.IOException ignored) {
                }
            });
            rightOutputPump.start();
        }

        if (background) {
            int jobId = getNextJobId();
            jobs.add(new Job(jobId, rightProcess.pid(), rightProcess, originalCommand, "Running"));
            System.out.println("[" + jobId + "] " + rightProcess.pid());
        } else {
            rightProcess.waitFor();
            try {
                rightProcess.getOutputStream().close();
            } catch (java.io.IOException ignored) {
            }
            // Close process input streams to unblock any reader/writer threads
            try {
                java.io.InputStream rin = rightProcess.getInputStream();
                if (rin != null) {
                    rin.close();
                }
            } catch (java.io.IOException ignored) {
            }
            try {
                java.io.InputStream lin = leftProcess.getInputStream();
                if (lin != null) {
                    lin.close();
                }
            } catch (java.io.IOException ignored) {
            }
            if (leftProcess.isAlive()) {
                leftProcess.destroy();
                if (!leftProcess.waitFor(500, java.util.concurrent.TimeUnit.MILLISECONDS)) {
                    leftProcess.destroyForcibly().waitFor();
                }
            }
            try {
                pump.join(2000);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
            if (pump.isAlive()) {
                try {
                    pump.interrupt();
                } catch (Exception ignored) {
                }
            }
            if (rightOutputPump != null) {
                try {
                    rightOutputPump.join(2000);
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                }
                if (rightOutputPump.isAlive()) {
                    try {
                        rightOutputPump.interrupt();
                    } catch (Exception ignored) {
                    }
                }
            }
        }
    }

    public static void main(String[] args) throws Exception {
        BufferedReader reader = new BufferedReader(new InputStreamReader(System.in));
        File currentDirectory = new File(".").getCanonicalFile();

        while (true) {
            System.out.print("$ ");
            String line = reader.readLine();
            if (line == null) {
                break;
            }

            String command = line.trim();
            if (command.isEmpty()) {
                reapCompletedJobs(System.out);
                continue;
            }

            ParsedCommand parsed = parseRedirection(parseCommand(command), currentDirectory);
            String[] parts = parsed.parts;
            if (parts.length > 0 && parts[parts.length - 1].equals("&")) {
                parsed.background = true;
                parts = Arrays.copyOf(parts, parts.length - 1);
                parsed.parts = parts;
            }
            if (parts.length == 0) {
                continue;
            }
            java.util.List<String[]> pipelineCommands = splitPipeline(parts);
            if (pipelineCommands.size() > 1) {
                runPipeline(pipelineCommands.get(0), pipelineCommands.get(1), currentDirectory, parsed.outputFile, parsed.errorFile, parsed.appendOutput, parsed.appendError, parsed.background, command);
                continue;
            }
            if (parts[0].equals("exit")) {
                break;
            }

            if (parts[0].equals("type")) {
                PrintStream out = openOutput(parsed.outputFile, parsed.appendOutput);
                PrintStream err = openError(parsed.errorFile, parsed.appendError);
                try {
                    if (parts.length > 1) {
                        String target = parts[1];
                        if (isBuiltin(target)) {
                            out.println(target + " is a shell builtin");
                        } else {
                            String executablePath = findExecutableInPath(target);
                            if (executablePath != null) {
                                out.println(target + " is " + executablePath);
                            } else {
                                out.println(target + ": not found");
                            }
                        }
                    } else {
                        out.println("type: not found");
                    }
                } finally {
                    if (parsed.outputFile != null) {
                        out.close();
                    }
                    if (parsed.errorFile != null) {
                        err.close();
                    }
                }
                reapCompletedJobs(System.out);
                continue;
            }

            if (parts[0].equals("pwd")) {
                PrintStream out = openOutput(parsed.outputFile, parsed.appendOutput);
                PrintStream err = openError(parsed.errorFile, parsed.appendError);
                try {
                    out.println(currentDirectory.getCanonicalPath());
                } finally {
                    if (parsed.outputFile != null) {
                        out.close();
                    }
                    if (parsed.errorFile != null) {
                        err.close();
                    }
                }
                reapCompletedJobs(System.out);
                continue;
            }

            if (parts[0].equals("cd")) {
                PrintStream err = openError(parsed.errorFile, parsed.appendError);
                try {
                    if (parts.length > 1) {
                        String target = parts[1];
                        File dir;
                        if (target.equals("~")) {
                            String home = System.getenv("HOME");
                            dir = home != null ? new File(home) : new File("~");
                        } else {
                            dir = new File(target);
                            if (!dir.isAbsolute()) {
                                dir = new File(currentDirectory, target);
                            }
                        }

                        if (dir.exists() && dir.isDirectory()) {
                            currentDirectory = dir.getCanonicalFile();
                        } else {
                            err.println("cd: " + target + ": No such file or directory");
                        }
                    } else {
                        err.println("cd: missing operand");
                    }
                } finally {
                    if (parsed.errorFile != null) {
                        err.close();
                    }
                }
                reapCompletedJobs(System.out);
                continue;
            }

            if (parts[0].equals("jobs")) {
                PrintStream out = openOutput(parsed.outputFile, parsed.appendOutput);
                PrintStream err = openError(parsed.errorFile, parsed.appendError);
                try {
                    printAllJobs(out);
                    removeCompletedJobs();
                } finally {
                    if (parsed.outputFile != null) {
                        out.close();
                    }
                    if (parsed.errorFile != null) {
                        err.close();
                    }
                }
                reapCompletedJobs(System.out);
                continue;
            }

            if (parts[0].equals("echo")) {
                PrintStream out = openOutput(parsed.outputFile, parsed.appendOutput);
                PrintStream err = openError(parsed.errorFile, parsed.appendError);
                try {
                    if (parts.length > 1) {
                        out.println(String.join(" ", Arrays.copyOfRange(parts, 1, parts.length)));
                    } else {
                        out.println();
                    }
                } finally {
                    if (parsed.outputFile != null) {
                        out.close();
                    }
                    if (parsed.errorFile != null) {
                        err.close();
                    }
                }
                reapCompletedJobs(System.out);
                continue;
            }

            if (parsed.background) {
                runExternalCommand(parts, currentDirectory, parsed.outputFile, parsed.errorFile, parsed.appendOutput, parsed.appendError, true, command);
                reapCompletedJobs(System.out);
                continue;
            }

            runExternalCommand(parts, currentDirectory, parsed.outputFile, parsed.errorFile, parsed.appendOutput, parsed.appendError, false, command);
            reapCompletedJobs(System.out);
        }
    }

    private static void runExternalCommand(String[] parts, File currentDirectory, File outputFile, File errorFile, boolean appendOutput, boolean appendError, boolean background, String originalCommand) throws Exception {
        String executablePath = findExecutableInPath(parts[0]);
        if (executablePath == null) {
            System.out.println(parts[0] + ": command not found");
            return;
        }

        ProcessBuilder processBuilder = new ProcessBuilder();
        processBuilder.command(parts);
        processBuilder.directory(currentDirectory);
        if (errorFile != null) {
            if (appendError) {
                processBuilder.redirectError(ProcessBuilder.Redirect.appendTo(errorFile));
            } else {
                processBuilder.redirectError(ProcessBuilder.Redirect.to(errorFile));
            }
        } else {
            processBuilder.redirectError(ProcessBuilder.Redirect.INHERIT);
        }
        if (outputFile != null) {
            if (appendOutput) {
                processBuilder.redirectOutput(ProcessBuilder.Redirect.appendTo(outputFile));
            } else {
                processBuilder.redirectOutput(ProcessBuilder.Redirect.to(outputFile));
            }
        } else {
            processBuilder.redirectOutput(ProcessBuilder.Redirect.INHERIT);
        }
        Process process = processBuilder.start();
        if (background) {
            String jobCommand = originalCommand.trim();
            if (jobCommand.endsWith("&")) {
                jobCommand = jobCommand.substring(0, jobCommand.length() - 1).trim();
            }
            int jobId = getNextJobId();
            jobs.add(new Job(jobId, process.pid(), process, jobCommand, "Running"));
            System.out.println("[" + jobId + "] " + process.pid());
        } else {
            process.waitFor();
        }
    }
}
