package eu.uniche.tool.authoring.platform.repository;

import org.springframework.http.HttpStatus;

import eu.uniche.tool.authoring.common.ApiException;

/**
 * The Repository refused a call or could not be asked. It is an {@link ApiException}, so unless a
 * caller handles it, the tool's own API answers with the same status and message.
 */
public class RepositoryException extends ApiException {

	public RepositoryException(HttpStatus status, String code, String message) {
		super(status, code, message);
	}

	/** The asset is not there, or not for this user; the Repository does not say which. */
	public boolean isGone() {
		return status() == HttpStatus.NOT_FOUND || status() == HttpStatus.FORBIDDEN;
	}

	/** The Repository is down, slow or broken, or answered something this tool cannot trust. */
	public static RepositoryException unavailable(Throwable cause) {
		RepositoryException ex = new RepositoryException(HttpStatus.SERVICE_UNAVAILABLE, "REPOSITORY_UNAVAILABLE",
				"The UNICHE Repository did not answer. Your project is not affected; please try again.");
		if (cause != null) {
			ex.initCause(cause);
		}
		return ex;
	}

}
