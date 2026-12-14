package com.bakdata.conquery;

import static com.bakdata.conquery.Constants.GROUPS;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;

import com.bakdata.conquery.handler.GroupHandler;
import com.bakdata.conquery.handler.SimpleWriter;
import com.bakdata.conquery.model.Group;
import com.github.javaparser.ParserConfiguration;
import com.github.javaparser.StaticJavaParser;
import io.github.classgraph.ClassGraph;
import io.github.classgraph.ScanResult;
import lombok.extern.slf4j.Slf4j;

@Slf4j
public class AutoDoc {

	public static void main(String[] args) throws IOException {
		configureJavaParser();

		new AutoDoc().start(new File(args.length == 0 ? "./docs/" : args[0]));
	}

	private static void configureJavaParser() {
		ParserConfiguration parserConfiguration = StaticJavaParser.getParserConfiguration();
		parserConfiguration.setLanguageLevel(ParserConfiguration.LanguageLevel.JAVA_17);
	}

	private final ScanResult scan;

	public AutoDoc() {
		scan = new ClassGraph()
				.enableAllInfo()
				//reject some packages that contain large libraries
				.rejectPackages(
						"groovy",
						"org.codehaus.groovy",
						"org.apache",
						"org.eclipse",
						"com.google"
				)
				.scan();
	}

	public void start(File docs) throws IOException {
		docs.mkdirs();
		for (Group group : GROUPS) {
			File target = new File(docs, group.getName().replace(' ', '-') + ".md");
			try (final SimpleWriter out = new SimpleWriter(
					new OutputStreamWriter(new FileOutputStream(target), StandardCharsets.UTF_8)
			)) {
				new GroupHandler(scan, group, out, docs.getCanonicalFile().getParentFile()).handle();
			}
			log.info("Written file {}", target.getCanonicalPath());
		}
	}
}
