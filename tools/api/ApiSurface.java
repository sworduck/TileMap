import java.nio.file.*;
import java.util.*;
import java.util.stream.Collectors;
import java.util.regex.Pattern;
import org.jetbrains.kotlin.cli.jvm.compiler.*;
import org.jetbrains.kotlin.config.CompilerConfiguration;
import org.jetbrains.kotlin.com.intellij.openapi.util.Disposer;
import org.jetbrains.kotlin.lexer.KtTokens;
import org.jetbrains.kotlin.psi.*;

/** Parse Kotlin source to retain default arguments, receiver names, type aliases and KDoc. */
public class ApiSurface {
    private static KtFile file;
    private static Path path;
    private static int line(KtElement element) {
        return 1 + file.getFileDocument().getLineNumber(element.getTextOffset());
    }

    private static final boolean snapshot = Boolean.getBoolean("tilemap.snapshot");

    // Preserve string literals (including spaces) and default expressions, but ignore comments,
    // layout, bodies, private construction details and property implementations.
    private static void appendTokens(org.jetbrains.kotlin.com.intellij.psi.PsiElement element,
                                     int end, StringBuilder out) {
        if (element == null || element.getTextRange().getStartOffset() >= end ||
                element instanceof org.jetbrains.kotlin.com.intellij.psi.PsiComment ||
                element instanceof org.jetbrains.kotlin.com.intellij.psi.PsiWhiteSpace) return;
        if (element.getFirstChild() == null || element instanceof KtStringTemplateExpression) {
            out.append(element.getText()).append(' ');
            return;
        }
        if (element instanceof KtPrimaryConstructor ctor &&
                (ctor.hasModifier(KtTokens.INTERNAL_KEYWORD) || ctor.hasModifier(KtTokens.PRIVATE_KEYWORD))) {
            out.append("<non-public constructor> ");
            return;
        }
        for (var child = element.getFirstChild(); child != null; child = child.getNextSibling())
            appendTokens(child, end, out);
    }

    private static String signature(KtDeclaration d) {
        var end = d.getTextRange().getEndOffset();
        org.jetbrains.kotlin.com.intellij.psi.PsiElement boundary = null;
        if (d instanceof KtClassOrObject c) boundary = c.getBody();
        else if (d instanceof KtSecondaryConstructor ctor) boundary = ctor.getValueParameterList() == null
            ? ctor.getBodyExpression() : ctor.getValueParameterList().getNextSibling();
        else if (d instanceof KtNamedFunction f)
            boundary = f.getEqualsToken() != null ? f.getEqualsToken() : f.getBodyExpression();
        else if (d instanceof KtProperty p) {
            if (p.getEqualsToken() != null) boundary = p.getEqualsToken();
            else if (p.getDelegate() != null) boundary = p.getDelegate();
            else if (!p.getAccessors().isEmpty()) boundary = p.getAccessors().get(0);
        }
        var result = new StringBuilder();
        appendTokens(d, boundary == null ? end : boundary.getTextRange().getStartOffset(), result);
        if (d instanceof KtProperty p && p.getSetter() != null) {
            for (var k : List.of(KtTokens.PRIVATE_KEYWORD, KtTokens.INTERNAL_KEYWORD, KtTokens.PROTECTED_KEYWORD))
                if (p.getSetter().hasModifier(k)) result.append(k).append(" set ");
        }
        return result.toString().strip().replace("\\", "\\\\").replace("\n", "\\n").replace("\t", "\\t");
    }

    private static void inspect(List<KtDeclaration> declarations, String owner) {
        for (var d : declarations) {
            boolean secondary = d instanceof KtSecondaryConstructor;
            if ((!secondary && !(d instanceof KtNamedDeclaration)) ||
                (!snapshot && (secondary || d instanceof KtEnumEntry)) ||
                d.hasModifier(KtTokens.PRIVATE_KEYWORD) || d.hasModifier(KtTokens.INTERNAL_KEYWORD) ||
                d.hasModifier(KtTokens.PROTECTED_KEYWORD)) continue;
            if (snapshot && d.getAnnotationEntries().stream().anyMatch(a ->
                a.getText().contains("DeprecationLevel.HIDDEN"))) continue;
            String kind;
            List<KtParameter> params = List.of();
            String receiver = "";
            if (d instanceof KtEnumEntry) kind = "entry";
            else if (d instanceof KtSecondaryConstructor ctor) {
                kind = "constructor";
                params = ctor.getValueParameters();
            } else if (d instanceof KtClassOrObject c) {
                kind = c instanceof KtObjectDeclaration ? "object" :
                    c instanceof KtClass cl && cl.isInterface() ? "interface" : "class";
                var ctor = c.getPrimaryConstructor();
                if (ctor != null && !ctor.hasModifier(KtTokens.INTERNAL_KEYWORD) &&
                    !ctor.hasModifier(KtTokens.PRIVATE_KEYWORD)) params = ctor.getValueParameters();
            } else if (d instanceof KtNamedFunction fn) {
                kind = "fun";
                params = fn.getValueParameters();
                if (fn.getReceiverTypeReference() != null) receiver = fn.getReceiverTypeReference().getText();
            } else if (d instanceof KtProperty p) {
                kind = p.isVar() ? "var" : "val";
            } else if (d instanceof KtTypeAlias) {
                kind = "alias";
            } else continue;
            var name = secondary ? "<init>" : ((KtNamedDeclaration)d).getName();
            if (name == null) continue;
            var doc = d.getDocComment();
            String text = doc == null ? "" : doc.getText();
            String missing = params.stream().map(KtParameter::getName).filter(n ->
                !Pattern.compile("@(?:param|property)\\s+" + Pattern.quote(n) + "(?![a-zA-Z0-9_])").matcher(text).find() &&
                !text.contains("[" + n + "]")).collect(Collectors.joining(","));
            String values = params.stream().map(p -> p.getName() + (p.hasDefaultValue() ? "?" : ""))
                .collect(Collectors.joining(","));
            String annotations = d.getAnnotationEntries().stream().map(a -> String.valueOf(a.getShortName()))
                .collect(Collectors.joining(","));
            System.out.println(String.join("\t", path.getName(0).toString(), path.toString().replace('\\', '/'),
                String.valueOf(line(d)), file.getPackageFqName().asString(), owner, kind, receiver, name,
                String.valueOf(params.size()), String.valueOf(params.stream().filter(p -> !p.hasDefaultValue()).count()),
                values, annotations, doc == null ? "no" : "yes", missing.isEmpty() ? "-" : missing) + (snapshot ? "\t" + signature(d) : ""));
            if (d instanceof KtClassOrObject c) inspect(c.getDeclarations(), owner.isEmpty() ? name : owner + "." + name);
        }
    }

    public static void main(String[] args) throws Exception {
        System.setOut(new java.io.PrintStream(System.out, true, java.nio.charset.StandardCharsets.UTF_8));
        var parent = Disposer.newDisposable();
        try {
            var config = new CompilerConfiguration();
            org.jetbrains.kotlin.cli.FrontendConfigurationKeysKt.setExtensionsStorage(config,
                new org.jetbrains.kotlin.compiler.plugin.CompilerPluginRegistrar.ExtensionStorage());
            var env = KotlinCoreEnvironment.createForProduction(parent, config, EnvironmentConfigFiles.JVM_CONFIG_FILES);
            var factory = new KtPsiFactory(env.getProject(), false);
            System.out.println("module\tfile\tline\tpackage\towner\tkind\treceiver\tname\tparameters\trequired\targuments\tannotations\tkdoc\tparams_without_reference" + (snapshot ? "\tsignature" : ""));
            for (String module : args) {
                var root = Path.of(module, "src");
                var sets = Set.of("commonMain", "androidMain", "desktopMain", "jvmSharedMain", "main");
                try (var stream = Files.walk(root)) {
                    for (var source : stream.filter(x -> x.toString().endsWith(".kt") &&
                            sets.contains(root.relativize(x).getName(0).toString())).sorted().toList()) {
                        path = source;
                        file = factory.createFile(path.getFileName().toString(), Files.readString(path).replace("\r\n","\n"));
                        inspect(file.getDeclarations(), "");
                    }
                }
            }
        } finally { Disposer.dispose(parent); }
    }
}
