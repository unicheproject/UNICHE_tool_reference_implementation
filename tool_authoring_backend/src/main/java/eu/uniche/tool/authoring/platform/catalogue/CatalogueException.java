package eu.uniche.tool.authoring.platform.catalogue;

import org.springframework.http.HttpStatus;

import eu.uniche.tool.authoring.common.ApiException;

/**
 * The Catalogue refused a call or could not be asked. It is an {@link ApiException}, so unless a
 * caller handles it, the tool's own API answers with the same status and message: a 403 from the
 * Catalogue reaches the browser as a 403.
 */
public class CatalogueException extends ApiException {

	public CatalogueException(HttpStatus status, String code, String message) {
		super(status, code, message);
	}

	public boolean isNotFound() {
		return status() == HttpStatus.NOT_FOUND;
	}

	/** The Catalogue is down, slow or broken. Nobody is authorized while this lasts. */
	static CatalogueException unavailable(Throwable cause) {
		CatalogueException ex = new CatalogueException(HttpStatus.SERVICE_UNAVAILABLE, "CATALOGUE_UNAVAILABLE",
				"The UNICHE Catalogue is temporarily unavailable. Please try again.");
		ex.initCause(cause);
		return ex;
	}

}
