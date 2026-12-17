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

	/**
	 * The Repository refused the user's token although this backend accepted it. A fresh sign-in
	 * may help; if it does not, the platform's configuration does. {@code 502}: the failure is
	 * upstream, and it must not look like this API's own {@code 401}.
	 */
	public static RepositoryException authRejected() {
		return new RepositoryException(HttpStatus.BAD_GATEWAY, "REPOSITORY_AUTH_REJECTED",
				"The UNICHE Repository did not accept your sign-in. Sign in again and retry. If this keeps "
						+ "happening, ask an administrator to check this tool's access to the Repository.");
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
