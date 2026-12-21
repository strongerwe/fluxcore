import com.sun.source.tree.*;
import com.sun.source.util.JavacTask;
import com.sun.source.util.TreeScanner;
import javax.tools.ToolProvider;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * 使用 JDK 语法树检查 Java 分支和循环是否显式使用大括号。
 *
 * <p>类型：class；源文件：CheckJavaBraces.java</p>
 * <p>创建时间：2026-12-21 11:01:50</p>
 *
 * @author stronger
 * @version 1.0.0
 * @since 2026-12-21
 */
public class CheckJavaBraces extends TreeScanner<Void, Void> {
    private CompilationUnitTree unit;
    private JavacTask task;
    private int violations;

    public static void main(String[] args) throws Exception {
        var paths = List.of(args);
        if (paths.isEmpty()) {
            var git = new ProcessBuilder("git", "ls-files", "-z", "--cached", "--others",
                    "--exclude-standard", "--", "*.java").redirectError(ProcessBuilder.Redirect.INHERIT).start();
            var output = new String(git.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            if (git.waitFor() != 0 || output.isEmpty()) {
                throw new IllegalStateException("请在项目根目录运行，或指定 Java 源文件");
            }
            paths = java.util.Arrays.stream(output.split("\0"))
                    .filter(name -> Files.isRegularFile(Path.of(name)))
                    .toList();
        }
        var check = new CheckJavaBraces();
        var compiler = ToolProvider.getSystemJavaCompiler();
        try (var files = compiler.getStandardFileManager(null, null, StandardCharsets.UTF_8)) {
            var errors = new javax.tools.DiagnosticCollector<javax.tools.JavaFileObject>();
            check.task = (JavacTask) compiler.getTask(null, files, errors, List.of("-proc:none"),
                    null, files.getJavaFileObjectsFromStrings(paths));
            for (var source : check.task.parse()) {
                check.unit = source;
                check.scan(source, null);
            }
            for (var diagnostic : errors.getDiagnostics()) {
                if (diagnostic.getKind() == javax.tools.Diagnostic.Kind.ERROR) {
                    throw new IllegalArgumentException(diagnostic.toString());
                }
            }
        }
        System.out.printf("检查 %d 个 Java 文件，发现 %d 处缺少大括号%n", paths.size(), check.violations);
        if (check.violations > 0) {
            System.exit(1);
        }
    }

    private void check(StatementTree body, String kind) {
        if (body instanceof BlockTree) {
            return;
        }
        var positions = com.sun.source.util.Trees.instance(task).getSourcePositions();
        var start = positions.getStartPosition(unit, body);
        System.err.printf("%s:%d: %s 缺少大括号%n", unit.getSourceFile().getName(),
                unit.getLineMap().getLineNumber(start), kind);
        violations++;
    }

    @Override
    public Void visitIf(IfTree node, Void unused) {
        check(node.getThenStatement(), "if");
        var other = node.getElseStatement();
        if (other != null && !(other instanceof IfTree)) {
            check(other, "else");
        }
        return super.visitIf(node, unused);
    }

    @Override
    public Void visitForLoop(ForLoopTree node, Void unused) {
        check(node.getStatement(), "for");
        return super.visitForLoop(node, unused);
    }

    @Override
    public Void visitEnhancedForLoop(EnhancedForLoopTree node, Void unused) {
        check(node.getStatement(), "增强 for");
        return super.visitEnhancedForLoop(node, unused);
    }
}
