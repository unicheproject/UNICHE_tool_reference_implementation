package eu.uniche.tool.authoring;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/**
 * Authoring backend of the UNICHE tool reference implementation.
 *
 * <p>The code is split in two layers, and the split is the template (docs/architecture.md):
 *
 * <ul>
 * <li><b>platform</b>: what every UNICHE tool does the same way. {@code platform.security} validates
 * the IdP's tokens, {@code platform.catalogue} talks to the UNICHE Catalogue with the user's token,
 * {@code platform.access} turns the Catalogue's answer into "may this user work on this project".
 * <li><b>tool</b>: what this particular tool is about. {@code organisation}, {@code project},
 * {@code asset}, {@code storage} and {@code publicapi}. Another tool replaces these.
 * </ul>
 */
@SpringBootApplication
@ConfigurationPropertiesScan
public class ToolAuthoringBackendApplication {

	public static void main(String[] args) {
		SpringApplication.run(ToolAuthoringBackendApplication.class, args);
	}

}
