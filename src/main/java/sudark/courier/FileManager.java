package sudark.courier;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class FileManager {
    public static List<List<String>> readCSV(File file) {
        List<List<String>> rows = new ArrayList<>();
        if (Files.notExists(file.toPath())) return rows;
        try {
            for (String line : Files.readAllLines(file.toPath())) {
                rows.add(new ArrayList<>(Arrays.asList(line.split(",", -1))));
            }
            return rows;
        } catch (IOException failure) {
            return null;
        }
    }

    public static boolean writeCSV(File file, List<List<String>> rows) {
        Path path = file.toPath().toAbsolutePath();
        try {
            Files.createDirectories(path.getParent());
            Path temp = Files.createTempFile(path.getParent(), "allowlist-", ".tmp");
            try {
                Files.write(temp, rows.stream().map(row -> String.join(",", row)).toList());
                Files.move(temp, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                return true;
            } finally {
                Files.deleteIfExists(temp);
            }
        } catch (IOException failure) {
            return false;
        }
    }
}