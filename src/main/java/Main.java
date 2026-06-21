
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
        boolean isWindows = System.getProperty("os.name").toLowerCase().contains("win");
        File directFile = new File(command);
        if (directFile.exists() && directFile.canExecute()) {
            return directFile.getAbsolutePath();
        }
        if (isWindows && !command.toLowerCase().endsWith(".exe")) {
            File directFileExe = new File(command + ".exe");
            if (directFileExe.exists() && directFileExe.canExecute()) {
                return directFileExe.getAbsolutePath();
            }
        }

        String pathEnv = System.getenv("PATH");
        if (pathEnv == null) {
            return null;
        }

        String[] dirs = pathEnv.split(File.pathSeparator);
        java.util.List<String> searchDirs = new java.util.ArrayList<>(Arrays.asList(dirs));
        if (isWindows) {
            searchDirs.add("C:\\Program Files\\Git\\usr\\bin");
        }

        for (String dir : searchDirs) {
            if (dir.isEmpty()) {
                dir = ".";
            }
            File file = new File(dir, command);
            if (file.exists() && file.canExecute()) {
                return file.getAbsolutePath();
            }
            if (isWindows) {
                File fileExe = new File(dir, command + ".exe");
                if (fileExe.exists() && fileExe.canExecute()) {
                    return fileExe.getAbsolutePath();
                }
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

    private static class PipelineStage {
        int index;
        String[] parts;
        boolean isBuiltin;
        Process process;
        Thread thread;
        java.io.InputStream readerInput;
        java.io.OutputStream writerOutput;
        java.io.OutputStream procInput;
        java.io.InputStream procOutput;
    }

    private static void runPipeline(java.util.List<String[]> commands, File currentDirectory, File outputFile, File errorFile, boolean appendOutput, boolean appendError, boolean background, String originalCommand) throws Exception {
        int n = commands.size();
        if (n < 2) {
            return;
        }

        // Validate and resolve executables for external commands
        for (int i = 0; i < n; i++) {
            String[] parts = commands.get(i);
            if (!isBuiltin(parts[0])) {
                String executable = findExecutableInPath(parts[0]);
                if (executable == null) {
                    System.out.println(parts[0] + ": command not found");
                    return;
                }
                parts[0] = executable;
            }
        }

        final java.io.OutputStream finalErr = (errorFile != null) ? new java.io.FileOutputStream(errorFile, appendError) : System.err;
        PipelineStage[] stages = new PipelineStage[n];

        // 1. Initialize and configure streams for each stage
        for (int i = 0; i < n; i++) {
            stages[i] = new PipelineStage();
            stages[i].index = i;
            stages[i].parts = commands.get(i);
            stages[i].isBuiltin = isBuiltin(stages[i].parts[0]);

            if (stages[i].isBuiltin) {
                // Setup Input
                if (i == 0) {
                    stages[i].readerInput = System.in;
                } else {
                    java.io.PipedInputStream pin = new java.io.PipedInputStream(8192);
                    java.io.PipedOutputStream pout = new java.io.PipedOutputStream(pin);
                    stages[i].readerInput = pin;
                    stages[i-1].procInput = pout;
                }

                // Setup Output
                if (i == n - 1) {
                    stages[i].writerOutput = (outputFile != null) ? new java.io.FileOutputStream(outputFile, appendOutput) : System.out;
                } else {
                    java.io.PipedInputStream pin = new java.io.PipedInputStream(8192);
                    java.io.PipedOutputStream pout = new java.io.PipedOutputStream(pin);
                    stages[i].writerOutput = pout;
                    stages[i].procOutput = pin;
                }
            } else {
                ProcessBuilder pb = new ProcessBuilder(stages[i].parts);
                pb.directory(currentDirectory);

                // Setup Input
                if (i == 0) {
                    pb.redirectInput(ProcessBuilder.Redirect.INHERIT);
                } else {
                    pb.redirectInput(ProcessBuilder.Redirect.PIPE);
                }

                // Setup Output
                if (i == n - 1) {
                    if (outputFile != null) {
                        pb.redirectOutput(appendOutput ? ProcessBuilder.Redirect.appendTo(outputFile) : ProcessBuilder.Redirect.to(outputFile));
                    } else {
                        pb.redirectOutput(ProcessBuilder.Redirect.INHERIT);
                    }
                } else {
                    pb.redirectOutput(ProcessBuilder.Redirect.PIPE);
                }

                // Setup Error
                if (errorFile != null) {
                    pb.redirectError(appendError ? ProcessBuilder.Redirect.appendTo(errorFile) : ProcessBuilder.Redirect.to(errorFile));
                } else {
                    pb.redirectError(ProcessBuilder.Redirect.INHERIT);
                }

                stages[i].process = pb.start();

                if (i > 0) {
                    stages[i].procInput = stages[i].process.getOutputStream();
                }
                if (i < n - 1) {
                    stages[i].procOutput = stages[i].process.getInputStream();
                }
            }
        }

        // 2. Start builtin threads
        for (int i = 0; i < n; i++) {
            if (stages[i].isBuiltin) {
                final PipelineStage currentStage = stages[i];
                currentStage.thread = new Thread(() -> {
                    try {
                        executeBuiltinForPipeline(currentStage.parts, currentDirectory, currentStage.readerInput, currentStage.writerOutput, finalErr);
                    } catch (Exception ignored) {
                    } finally {
                        if (currentStage.writerOutput != null && currentStage.writerOutput != System.out && currentStage.writerOutput != System.err) {
                            try { currentStage.writerOutput.close(); } catch (Exception ignored) {}
                        }
                        if (currentStage.readerInput != null && currentStage.readerInput != System.in) {
                            try { currentStage.readerInput.close(); } catch (Exception ignored) {}
                        }
                    }
                });
                currentStage.thread.start();
            }
        }

        // 3. Start pumps between consecutive stages
        Thread[] pumps = new Thread[n - 1];
        for (int i = 0; i < n - 1; i++) {
            final int idx = i;
            pumps[i] = new Thread(() -> {
                try {
                    java.io.InputStream in = stages[idx].procOutput;
                    java.io.OutputStream out = stages[idx+1].procInput;
                    byte[] buffer = new byte[8192];
                    int len;
                    while ((len = in.read(buffer)) != -1) {
                        out.write(buffer, 0, len);
                        out.flush();
                    }
                } catch (java.io.IOException ignored) {
                } finally {
                    try {
                        if (stages[idx+1].procInput != null) {
                            stages[idx+1].procInput.close();
                        }
                    } catch (Exception ignored) {}
                    try {
                        if (stages[idx].procOutput != null) {
                            stages[idx].procOutput.close();
                        }
                    } catch (Exception ignored) {}
                }
            });
            pumps[i].start();
        }

        // 4. Wait for execution or register background job
        if (background) {
            PipelineStage lastStage = stages[n - 1];
            int jobId = getNextJobId();
            if (lastStage.isBuiltin) {
                jobs.add(new Job(jobId, lastStage.thread.getId(), null, originalCommand, "Running"));
            } else {
                jobs.add(new Job(jobId, lastStage.process.pid(), lastStage.process, originalCommand, "Running"));
            }
            System.out.println("[" + jobId + "] " + (lastStage.isBuiltin ? lastStage.thread.getId() : lastStage.process.pid()));
        } else {
            // Wait for last stage
            if (stages[n - 1].isBuiltin) {
                stages[n - 1].thread.join();
            } else {
                stages[n - 1].process.waitFor();
            }

            // Cleanup earlier stages if they are still alive
            for (int i = 0; i < n - 1; i++) {
                if (stages[i].isBuiltin) {
                    stages[i].thread.interrupt();
                } else {
                    if (stages[i].process != null && stages[i].process.isAlive()) {
                        stages[i].process.destroy();
                        try {
                            if (!stages[i].process.waitFor(500, java.util.concurrent.TimeUnit.MILLISECONDS)) {
                                stages[i].process.destroyForcibly().waitFor();
                            }
                        } catch (Exception ignored) {
                        }
                    }
                }
            }

            // Join pump threads
            for (int i = 0; i < n - 1; i++) {
                try {
                    pumps[i].join(2000);
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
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
                runPipeline(pipelineCommands, currentDirectory, parsed.outputFile, parsed.errorFile, parsed.appendOutput, parsed.appendError, parsed.background, command);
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

        parts[0] = executablePath;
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
