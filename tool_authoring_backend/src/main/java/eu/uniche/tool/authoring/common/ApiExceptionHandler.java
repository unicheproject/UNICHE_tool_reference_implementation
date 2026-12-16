package eu.uniche.tool.authoring.common;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;

/**
 * One error format for the whole API: {@code {"code": "...", "message": "..."}}, the same shape
 * the UNICHE Catalogue uses, so a frontend handles both alike.
 */
@RestControllerAdvice
public class ApiExceptionHandler {

	private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

	/** @param code stable identifier for programs; @param message text for people */
	public record ErrorBody(String code, String message) {
	}

	@ExceptionHandler(ApiException.class)
	ResponseEntity<ErrorBody> handle(ApiException ex) {
		if (ex.status().is5xxServerError()) {
			log.warn("{}: {}", ex.code(), ex.getMessage());
		}
		return ResponseEntity.status(ex.status()).body(new ErrorBody(ex.code(), ex.getMessage()));
	}

	@ExceptionHandler(MaxUploadSizeExceededException.class)
	ResponseEntity<ErrorBody> tooLarge(MaxUploadSizeExceededException ex) {
		return ResponseEntity.status(HttpStatus.CONTENT_TOO_LARGE)
			.body(new ErrorBody("FILE_TOO_LARGE", "The file is larger than the upload limit."));
	}

	/** A path variable that is not a UUID names nothing that exists. */
	@ExceptionHandler(MethodArgumentTypeMismatchException.class)
	ResponseEntity<ErrorBody> badId(MethodArgumentTypeMismatchException ex) {
		return ResponseEntity.status(HttpStatus.NOT_FOUND).body(new ErrorBody("NOT_FOUND", "Not found."));
	}

	@ExceptionHandler({ HttpMessageNotReadableException.class, MissingServletRequestPartException.class })
	ResponseEntity<ErrorBody> unreadable(Exception ex) {
		return ResponseEntity.badRequest().body(new ErrorBody("INVALID_REQUEST", "The request could not be read."));
	}

}
