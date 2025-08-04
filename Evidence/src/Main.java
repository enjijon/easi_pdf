import javafx.application.Application;
import javafx.application.Platform;
import javafx.concurrent.Task;
import javafx.geometry.Insets;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.layout.VBox;
import javafx.stage.DirectoryChooser;
import javafx.stage.Stage;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

public class Main extends Application {

    private static final long MAX_SIZE = 512 * 512 + 9 * 1024 * 1024; // 10MB

    public static void main(String[] args) {
        launch(args);
    }

    @Override
    public void start(Stage primaryStage) {
        primaryStage.setTitle("Zip to PDF Converter");

        Button selectBtn = new Button("Select Folder with ZIPs");
        ProgressIndicator progressIndicator = new ProgressIndicator();
        progressIndicator.setVisible(false);

        selectBtn.setOnAction(e -> {
            DirectoryChooser chooser = new DirectoryChooser();
            chooser.setTitle("Select Folder Containing ZIPs");
            File folder = chooser.showDialog(null);
            if (folder == null) return;

            progressIndicator.setVisible(true);
            selectBtn.setDisable(true);

            Task<Void> task = new Task<Void>() {
                @Override
                protected Void call() throws Exception {
                    processFolder(folder);
                    return null;
                }

                @Override
                protected void succeeded() {
                    progressIndicator.setVisible(false);
                    selectBtn.setDisable(false);
                    showAlert("All PDFs generated in: " + new File(folder, "pdf_output").getAbsolutePath());
                }

                @Override
                protected void failed() {
                    progressIndicator.setVisible(false);
                    selectBtn.setDisable(false);
                    showAlert("Error occurred during processing.");
                }
            };

            new Thread(task).start();
        });

        VBox root = new VBox(20, selectBtn, progressIndicator);
        root.setPadding(new Insets(30));
        root.setAlignment(javafx.geometry.Pos.CENTER);

        primaryStage.setScene(new Scene(root, 400, 200));
        primaryStage.show();
    }

    private void processFolder(File folder) throws IOException {
        File outputDir = new File(folder, "pdf_output");
        outputDir.mkdirs();

        File[] zipFiles = folder.listFiles((dir, name) -> name.toLowerCase().endsWith(".zip"));
        if (zipFiles == null || zipFiles.length == 0) {
            Platform.runLater(() -> showAlert("No ZIP files found."));
            return;
        }

        for (File zip : zipFiles) {
            try {
                processZip(zip, outputDir);
            } catch (Exception ex) {
                ex.printStackTrace();
                Platform.runLater(() -> showAlert("Error processing: " + zip.getName()));
            }
        }
    }

    //    private void processZip(File zipFile, File outputDir) throws IOException {
//        String baseName = zipFile.getName().replaceFirst("[.][^.]+$", "");
//        Path tempDir = Files.createTempDirectory(baseName);
//
//        try (ZipInputStream zis = new ZipInputStream(new FileInputStream(zipFile))) {
//            ZipEntry entry;
//            while ((entry = zis.getNextEntry()) != null) {
//                if (!entry.isDirectory() && entry.getName().matches(".*\\.(png|jpg|jpeg|bmp|gif)$")) {
//                    File outFile = new File(tempDir.toFile(), new File(entry.getName()).getName());
//                    try (FileOutputStream fos = new FileOutputStream(outFile)) {
//                        zis.transferTo(fos);
//                    }
//                }
//            }
//        }
//
//        File[] images = tempDir.toFile().listFiles((dir, name) -> name.matches(".*\\.(png|jpg|jpeg|bmp|gif)$"));
//        if (images == null || images.length == 0) return;
//
//        Arrays.sort(images, Comparator.comparing(File::getName));
//        List<File> batch = new ArrayList<>();
//        int part = 1;
//
//        for (File img : images) {
//            batch.add(img);
//            File testPdf = File.createTempFile("test", ".pdf");
//            createPdf(batch, testPdf);
//
//            if (testPdf.length() > MAX_SIZE) {
//                batch.remove(batch.size() - 1); // last one pushed it over
//                if (!batch.isEmpty()) {
//                    File outputPdf = new File(outputDir, baseName + "-" + part++ + ".pdf");
//                    createPdf(batch, outputPdf);
//                }
//                batch.clear();
//                batch.add(img);
//            }
//
//            testPdf.delete();
//        }
//
//        if (!batch.isEmpty()) {
//            File outputPdf = new File(outputDir, baseName + "-" + part + ".pdf");
//            createPdf(batch, outputPdf);
//        }
//
//        // Cleanup temp files
//        for (File f : Objects.requireNonNull(tempDir.toFile().listFiles())) f.delete();
//        Files.delete(tempDir);
//    }
    private void processZip(File zipFile, File outputDir) throws IOException {
        String baseName = zipFile.getName().replaceFirst("[.][^.]+$", "");
        Path tempDir = Files.createTempDirectory(baseName);

        // Extract images in sorted order directly while unzipping
        List<File> extractedImages = new ArrayList<>();

        try (ZipInputStream zis = new ZipInputStream(new FileInputStream(zipFile))) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                if (!entry.isDirectory() && entry.getName().matches(".*\\.(png|jpg|jpeg|bmp|gif)$")) {
                    // Extract to temp file
                    File outFile = new File(tempDir.toFile(), new File(entry.getName()).getName());
                    try (FileOutputStream fos = new FileOutputStream(outFile)) {
                        zis.transferTo(fos);
                    }
                    extractedImages.add(outFile);
                }
            }
        }

        // Sort extracted images by filename to preserve order
        extractedImages.sort(Comparator.comparing(File::getName));

        // Batch images by total file size <= MAX_SIZE
        List<List<File>> batches = new ArrayList<>();
        List<File> currentBatch = new ArrayList<>();
        long currentBatchSize = 0;

        for (File img : extractedImages) {
            long imgSize = img.length();
            if (currentBatchSize + imgSize > MAX_SIZE && !currentBatch.isEmpty()) {
                batches.add(new ArrayList<>(currentBatch));
                currentBatch.clear();
                currentBatchSize = 0;
            }
            currentBatch.add(img);
            currentBatchSize += imgSize;
        }
        if (!currentBatch.isEmpty()) {
            batches.add(currentBatch);
        }

        // Create one PDF per batch
        int part = 1;
        for (List<File> batch : batches) {
            File outputPdf = new File(outputDir, baseName + "-" + part++ + ".pdf");
            createPdf(batch, outputPdf);
        }

        // Cleanup temp extracted images
        for (File f : Objects.requireNonNull(tempDir.toFile().listFiles())) {
            f.delete();
        }
        Files.delete(tempDir);
    }

    private void createPdf(List<File> images, File output) throws IOException {
        try (PDDocument doc = new PDDocument()) {
            for (File imgFile : images) {
                BufferedImage bimg = ImageIO.read(imgFile);
                PDImageXObject pdImage = PDImageXObject.createFromFileByContent(imgFile, doc);

                PDPage page = new PDPage(new PDRectangle(bimg.getWidth(), bimg.getHeight()));
                doc.addPage(page);

                try (PDPageContentStream content = new PDPageContentStream(doc, page)) {
                    content.drawImage(pdImage, 0, 0, bimg.getWidth(), bimg.getHeight());
                }
            }
            doc.save(output);
        }
    }

    private void showAlert(String msg) {
        Alert alert = new Alert(Alert.AlertType.INFORMATION);
        alert.setHeaderText(null);
        alert.setContentText(msg);
        alert.showAndWait();
    }
}
