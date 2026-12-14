import java.io.File;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.rendering.PDFRenderer;
class ReadSamplePdfs {
    public static void main(String[] args) throws Exception {
        for (String path : args) {
            File file = new File(path);
            try (var document = Loader.loadPDF(file)) {
                var page = new PDFRenderer(document).renderImage(0, 0.3f);
                if (document.getNumberOfPages() != 1 || page.getWidth() < 100 || page.getHeight() < 100) {
                    throw new IllegalStateException("Unexpected PDF geometry for " + file.getName());
                }
                System.out.printf("PASS %s one page, rendered %dx%d%n", file.getName(), page.getWidth(), page.getHeight());
            }
        }
    }
}
