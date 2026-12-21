import com.sun.source.tree.MethodTree;
import com.sun.source.util.JavacTask;
import com.sun.source.util.TreePathScanner;
import com.sun.source.util.Trees;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.Modifier;
import javax.lang.model.element.TypeElement;
import javax.lang.model.util.ElementFilter;
import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaFileObject;
import javax.tools.ToolProvider;

/**
 * 使用编译器的类型信息检查 Java 重写方法是否声明了 @Override。
 *
 * <p>类型：class；源文件：CheckJavaOverrides.java</p>
 * <p>创建时间：2026-12-21 13:41:00</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-21
 */
public class CheckJavaOverrides extends TreePathScanner<Void, Void> {
    private final JavacTask task;
    private final Trees trees;
    private int missing;

    private CheckJavaOverrides(JavacTask task) {
        this.task = task;
        this.trees = Trees.instance(task);
    }

    public static void main(String[] args) throws Exception {
        var paths = List.of(args);
        if (paths.isEmpty()) {
            var git = new ProcessBuilder("git", "ls-files", "-z", "--cached", "--others",
                    "--exclude-standard", "--", "*.java").redirectError(ProcessBuilder.Redirect.INHERIT).start();
            var output = new String(git.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            paths = Arrays.stream(output.split("\0")).filter(p -> Files.isRegularFile(Path.of(p))).toList();
            if (git.waitFor() != 0 || paths.isEmpty()) {
                throw new IllegalStateException("无法获取 Java 源文件");
            }
        }
        var compiler = ToolProvider.getSystemJavaCompiler();
        try (var files = compiler.getStandardFileManager(null, null, StandardCharsets.UTF_8)) {
            var options = List.of("-proc:none", "-classpath", classpath());
            var diagnostics = new DiagnosticCollector<JavaFileObject>();
            var task = (JavacTask) compiler.getTask(null, files, diagnostics, options, null,
                    files.getJavaFileObjectsFromStrings(paths));
            var units = task.parse();
            task.analyze();
            for (var diagnostic : diagnostics.getDiagnostics()) {
                if (diagnostic.getKind() == Diagnostic.Kind.ERROR) {
                    throw new IllegalStateException("源码解析失败，请核对 Maven 类路径。\n" + diagnostic);
                }
            }
            var check = new CheckJavaOverrides(task);
            for (var unit : units) {
                check.scan(unit, null);
            }
            System.out.printf("检查 %d 个 Java 文件，发现 %d 处缺少 @Override%n", paths.size(), check.missing);
            if (check.missing > 0) {
                System.exit(1);
            }
        }
    }

    private static String classpath() throws java.io.IOException {
        var entries = new java.util.LinkedHashSet<String>();
        try (var paths = Files.newDirectoryStream(Path.of("."), "fluxcore-*")) {
            for (var path : paths) {
                var file = path.resolve("target/override-classpath.txt");
                if (Files.isRegularFile(file)) {
                    entries.addAll(Arrays.asList(Files.readString(file).strip().split(File.pathSeparator)));
                }
            }
        }
        return String.join(File.pathSeparator, entries);
    }

    @Override
    public Void visitMethod(MethodTree tree, Void unused) {
        if (trees.getElement(getCurrentPath()) instanceof ExecutableElement method
                && method.getKind() == ElementKind.METHOD
                && !method.getModifiers().contains(Modifier.STATIC)
                && method.getAnnotation(Override.class) == null && overrides(method)) {
            var unit = getCurrentPath().getCompilationUnit();
            long offset = trees.getSourcePositions().getStartPosition(unit, tree);
            System.out.printf("%s:%d: %s 缺少 @Override%n", unit.getSourceFile().getName(),
                    unit.getLineMap().getLineNumber(offset), method);
            missing++;
        }
        return super.visitMethod(tree, unused);
    }

    private boolean overrides(ExecutableElement method) {
        var owner = (TypeElement) method.getEnclosingElement();
        var types = task.getTypes();
        var elements = task.getElements();
        for (var parent : types.directSupertypes(owner.asType())) {
            var members = elements.getAllMembers((TypeElement) types.asElement(parent));
            for (var candidate : ElementFilter.methodsIn(members)) {
                if (elements.overrides(method, candidate, owner)) {
                    return true;
                }
            }
        }
        return false;
    }
}
