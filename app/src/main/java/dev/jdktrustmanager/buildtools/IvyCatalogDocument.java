package dev.jdktrustmanager.buildtools;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.time.Instant;
import java.util.List;

/** ivy-versions.json: the last Apache Ivy version list fetched. */
@JsonIgnoreProperties(ignoreUnknown = true)
public record IvyCatalogDocument(Instant fetchedAt, List<String> versions) {
}
