package com.codecrafthub.controller;

import com.codecrafthub.model.Course;
import com.codecrafthub.service.CourseService;
import com.codecrafthub.service.CourseService.CourseNotFoundException;
import com.codecrafthub.service.CourseService.StorageException;
import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.validation.Valid;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import tools.jackson.core.JacksonException;

import java.net.URI;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

/**
 * The REST controller: it receives HTTP requests and returns HTTP responses.
 *
 * @RestController means every method's return value is converted to JSON
 * (by Jackson) and sent as the response body.
 *
 * @RequestMapping("/api/courses") puts every endpoint in this class under /api/courses.
 *
 * The controller stays thin: it handles HTTP details (URLs, status codes) and
 * passes the real work to CourseService.
 *
 *   Method   URL                 What it does           Success status
 *   ------   ------------------  ---------------------  --------------
 *   POST     /api/courses        Add a new course       201 Created
 *   GET      /api/courses        Get all courses        200 OK
 *   GET      /api/courses/{id}   Get one course         200 OK
 *   PUT      /api/courses/{id}   Update a course        200 OK
 *   DELETE   /api/courses/{id}   Delete a course        204 No Content
 */
@RestController
@RequestMapping("/api/courses")
public class CourseController {

    private static final Logger log = LoggerFactory.getLogger(CourseController.class);

    private final CourseService courseService;

    /** Spring automatically passes in the CourseService (dependency injection). */
    public CourseController(CourseService courseService) {
        this.courseService = courseService;
    }

    // =====================================================================
    // Endpoints
    // =====================================================================

    /**
     * POST /api/courses: add a new course.
     *
     * @RequestBody tells Spring to convert the JSON request body into a Course.
     * @Valid tells Spring to check the validation rules in Course (@NotBlank, @NotNull).
     *        If a rule fails, this method never runs; handleValidationErrors() below runs instead.
     *
     * Returns 201 Created and a Location header with the URL of the new course.
     */
    @PostMapping
    public ResponseEntity<Course> createCourse(@Valid @RequestBody Course course) {
        Course created = courseService.createCourse(course);
        URI location = URI.create("/api/courses/" + created.getId());
        return ResponseEntity.created(location).body(created);
    }

    /** GET /api/courses: get all courses. Returns [] if there are none yet. */
    @GetMapping
    public List<Course> getAllCourses() {
        return courseService.getAllCourses();
    }

    /**
     * GET /api/courses/{id}: get one course.
     *
     * @PathVariable takes the {id} part of the URL. For /api/courses/3, id = 3.
     */
    @GetMapping("/{id}")
    public Course getCourseById(@PathVariable long id) {
        return courseService.getCourseById(id);
    }

    /**
     * PUT /api/courses/{id}: update a course.
     *
     * PUT replaces the whole course, so all required fields must be sent again.
     * The id and created_at fields cannot be changed.
     */
    @PutMapping("/{id}")
    public Course updateCourse(@PathVariable long id, @Valid @RequestBody Course course) {
        return courseService.updateCourse(id, course);
    }

    /**
     * DELETE /api/courses/{id}: delete a course.
     *
     * Returns 204 No Content: it worked, and there is nothing to send back.
     */
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteCourse(@PathVariable long id) {
        courseService.deleteCourse(id);
    }

    // =====================================================================
    // Error handling
    //
    // When an endpoint above throws an exception, Spring looks here for a method
    // marked @ExceptionHandler for that exception type. Each one returns a clear
    // JSON error with the right HTTP status code, instead of a generic error page.
    //
    // Every error response has the same shape, for example:
    // {
    //   "timestamp": "2026-12-21T10:15:30Z",
    //   "status": 400,
    //   "error": "Bad Request",
    //   "message": "Validation failed",
    //   "details": ["name is required", "target_date is required (format: YYYY-MM-DD)"]
    // }
    // =====================================================================

    /** The JSON body of every error response. "details" is left out when it is empty. */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record ApiError(Instant timestamp, int status, String error, String message, List<String> details) {

        static ResponseEntity<ApiError> of(HttpStatus status, String message, List<String> details) {
            Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
            ApiError body = new ApiError(now, status.value(), status.getReasonPhrase(), message, details);
            return ResponseEntity.status(status).body(body);
        }

        static ResponseEntity<ApiError> of(HttpStatus status, String message) {
            return of(status, message, List.of());
        }
    }

    /**
     * Missing required fields → 400 Bad Request.
     * Spring throws MethodArgumentNotValidException when a @Valid check fails.
     * We collect every broken rule so the client can fix them all in one go.
     */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiError> handleValidationErrors(MethodArgumentNotValidException ex) {
        List<String> details = ex.getBindingResult().getFieldErrors().stream()
                .map(FieldError::getDefaultMessage) // the "message" from @NotBlank / @NotNull
                .sorted()
                .toList();
        return ApiError.of(HttpStatus.BAD_REQUEST, "Validation failed", details);
    }

    /**
     * Course not found → 404 Not Found.
     */
    @ExceptionHandler(CourseNotFoundException.class)
    public ResponseEntity<ApiError> handleNotFound(CourseNotFoundException ex) {
        return ApiError.of(HttpStatus.NOT_FOUND, ex.getMessage());
    }

    /**
     * Invalid status value, bad date format, or broken JSON → 400 Bad Request.
     *
     * Spring throws HttpMessageNotReadableException when Jackson cannot convert the
     * request body into a Course. The real reason is in the exception's "cause chain"
     * (an exception wrapped inside another), so we look through it to find out what went wrong.
     */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiError> handleUnreadableBody(HttpMessageNotReadableException ex) {
        for (Throwable cause = ex; cause != null; cause = cause.getCause()) {

            // A Jackson error knows which JSON field it was reading when it failed.
            if (cause instanceof JacksonException jacksonError && !jacksonError.getPath().isEmpty()) {
                String field = jacksonError.getPath().getLast().getPropertyName();
                if ("status".equals(field)) {
                    // Course.Status.fromLabel() rejected the value, e.g. "Done" or "in progress"
                    return ApiError.of(HttpStatus.BAD_REQUEST,
                            "Invalid status. status must be exactly one of: " + Course.Status.ALLOWED_VALUES);
                }
                if ("target_date".equals(field)) {
                    return ApiError.of(HttpStatus.BAD_REQUEST,
                            "Invalid target_date. Use a real date in the format YYYY-MM-DD, e.g. \"2027-03-31\"");
                }
                if (field != null) {
                    return ApiError.of(HttpStatus.BAD_REQUEST, "Invalid value for field '" + field + "'");
                }
            }
        }
        // Anything else: the body is missing or is not valid JSON at all.
        return ApiError.of(HttpStatus.BAD_REQUEST, "Request body is missing or is not valid JSON");
    }

    /**
     * An {id} that is not a number, e.g. /api/courses/abc → 400 Bad Request.
     */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ApiError> handleTypeMismatch(MethodArgumentTypeMismatchException ex) {
        return ApiError.of(HttpStatus.BAD_REQUEST,
                "Invalid value '" + ex.getValue() + "' for '" + ex.getName() + "'. It must be a whole number.");
    }

    /**
     * File read/write errors → 500 Internal Server Error.
     *
     * We log the full technical details on the server for the developer,
     * but send the client only a short, safe message.
     */
    @ExceptionHandler(StorageException.class)
    public ResponseEntity<ApiError> handleStorageError(StorageException ex) {
        log.error("Storage error", ex);
        return ApiError.of(HttpStatus.INTERNAL_SERVER_ERROR,
                "Could not save or load course data. Please try again later.");
    }
}
