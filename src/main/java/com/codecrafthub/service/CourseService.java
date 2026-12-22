package com.codecrafthub.service;

import com.codecrafthub.model.Course;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * The service layer: the business logic and the file storage for courses.
 *
 * How storage works:
 *   - At startup we read courses.json once into a List in memory.
 *   - Reads (GET) are answered from that in-memory list, which is fast.
 *   - Every change (create, update, delete) writes the whole list back to courses.json,
 *     so the data survives a restart.
 *
 * @Service tells Spring to create one instance of this class and hand it to
 * anyone who needs it, such as the CourseController.
 */
@Service
public class CourseService {

    private static final Logger log = LoggerFactory.getLogger(CourseService.class);

    /** Tells Jackson the file holds a JSON array of Course objects: [ {...}, {...} ] */
    private static final TypeReference<List<Course>> COURSE_LIST_TYPE = new TypeReference<>() {
    };

    /**
     * Jackson's JSON converter. We ask Spring for the one it already configured
     * instead of creating our own, so the file uses the same JSON format as the API
     * (for example, dates written as "2027-03-31").
     */
    private final JsonMapper jsonMapper;

    /** Location of the JSON file. */
    private final Path dataFile;

    /** All courses, kept in memory. Replaced, never edited, after each successful save. */
    private List<Course> courses = new ArrayList<>();

    /** The ID the next new course will get. */
    private long nextId = 1;

    /**
     * Spring calls this constructor and passes in the dependencies ("dependency injection").
     *
     * @Value reads the "codecrafthub.data-file" setting, for example from
     * application.properties. If it is not set, the default "courses.json"
     * is used, meaning a file in the folder the app is started from.
     */
    public CourseService(JsonMapper jsonMapper,
                         @Value("${codecrafthub.data-file:courses.json}") String dataFilePath) {
        this.jsonMapper = jsonMapper;
        this.dataFile = Path.of(dataFilePath).toAbsolutePath();
    }

    /**
     * @PostConstruct: Spring runs this once, right after creating the service and
     * before the app starts accepting requests.
     *
     * If courses.json does not exist, we create it with an empty list: []
     * If it exists, we load its contents.
     * If it exists but cannot be read (e.g. the JSON is broken), the app stops
     * with a clear error instead of silently overwriting your data.
     */
    @PostConstruct
    public synchronized void loadCoursesFromFile() {
        if (Files.notExists(dataFile)) {
            log.info("Data file not found. Creating a new empty one at {}", dataFile);
            writeToFile(List.of());
            courses = new ArrayList<>();
        } else {
            courses = new ArrayList<>(readFromFile());
            log.info("Loaded {} course(s) from {}", courses.size(), dataFile);
        }

        // Continue numbering after the highest existing ID, so IDs stay unique.
        nextId = courses.stream()
                .map(Course::getId)
                .filter(Objects::nonNull)
                .mapToLong(Long::longValue)
                .max()
                .orElse(0) + 1;
    }

    // ---------------------------------------------------------------------
    // CRUD operations: Create, Read, Update, Delete
    //
    // Every public method is "synchronized": only one request at a time may run it.
    // Without this, two requests arriving together could both get the same ID,
    // or one request's file write could overwrite the other's change.
    // ---------------------------------------------------------------------

    /** Returns every course. */
    public synchronized List<Course> getAllCourses() {
        // Return a copy so callers cannot accidentally change our internal list.
        return List.copyOf(courses);
    }

    /** Returns one course, or throws CourseNotFoundException (which becomes a 404). */
    public synchronized Course getCourseById(long id) {
        return courses.stream()
                .filter(course -> course.getId() == id)
                .findFirst()
                .orElseThrow(() -> new CourseNotFoundException(id));
    }

    /** Adds a new course, giving it an ID and a creation timestamp. */
    public synchronized Course createCourse(Course newCourse) {
        // The server decides these two fields. Whatever the client sent is overwritten.
        newCourse.setId(nextId);
        newCourse.setCreatedAt(now());

        // Build the new list, save it, and only then replace the in-memory list.
        // If saving fails, the in-memory data stays unchanged and matches the file.
        List<Course> updated = new ArrayList<>(courses);
        updated.add(newCourse);
        writeToFile(updated);

        courses = updated;
        nextId++;
        return newCourse;
    }

    /**
     * Replaces an existing course with new values (this is what PUT means).
     * The ID and created_at timestamp are kept from the original course.
     */
    public synchronized Course updateCourse(long id, Course changes) {
        Course existing = getCourseById(id); // throws 404 if not found

        changes.setId(existing.getId());
        changes.setCreatedAt(existing.getCreatedAt());

        List<Course> updated = new ArrayList<>(courses);
        updated.set(updated.indexOf(existing), changes);
        writeToFile(updated);

        courses = updated;
        return changes;
    }

    /** Deletes a course, or throws CourseNotFoundException if there is none with this ID. */
    public synchronized void deleteCourse(long id) {
        Course existing = getCourseById(id); // throws 404 if not found

        List<Course> updated = new ArrayList<>(courses);
        updated.remove(existing);
        writeToFile(updated);

        courses = updated;
    }

    // ---------------------------------------------------------------------
    // File helpers
    // ---------------------------------------------------------------------

    /** Reads courses.json and converts the JSON array into a List of Course objects. */
    private List<Course> readFromFile() {
        try {
            String json = Files.readString(dataFile, StandardCharsets.UTF_8);
            if (json.isBlank()) {
                return List.of(); // treat an empty file as "no courses yet"
            }
            return jsonMapper.readValue(json, COURSE_LIST_TYPE);
        } catch (IOException e) {
            // The file exists but could not be opened (permissions, locked by another program, ...)
            throw new StorageException("Could not read data file " + dataFile, e);
        } catch (JacksonException | Course.InvalidStatusException e) {
            // The file was read but does not contain valid course JSON
            throw new StorageException("Data file " + dataFile + " does not contain valid course JSON: "
                    + e.getMessage(), e);
        }
    }

    /**
     * Writes the list to courses.json as nicely indented JSON.
     *
     * To keep the file safe, we first write to a temporary file and then move it
     * into place. If the app crashes in the middle of writing, the original
     * courses.json is still intact rather than half-written.
     */
    private void writeToFile(List<Course> coursesToSave) {
        Path tempFile = dataFile.resolveSibling(dataFile.getFileName() + ".tmp");
        try {
            String json = jsonMapper.writerWithDefaultPrettyPrinter().writeValueAsString(coursesToSave);

            Path parentDir = dataFile.getParent();
            if (parentDir != null) {
                Files.createDirectories(parentDir); // make sure the folder exists
            }
            Files.writeString(tempFile, json, StandardCharsets.UTF_8);

            try {
                Files.move(tempFile, dataFile,
                        StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                // Some file systems can't do an atomic move. Fall back to a normal move.
                Files.move(tempFile, dataFile, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException | JacksonException e) {
            deleteQuietly(tempFile); // don't leave a stray courses.json.tmp behind
            throw new StorageException("Could not write data file " + dataFile, e);
        }
    }

    /** Deletes a file if it exists, ignoring any error (used only for cleanup). */
    private static void deleteQuietly(Path file) {
        try {
            Files.deleteIfExists(file);
        } catch (IOException ignored) {
            // Nothing more we can do; the next successful save overwrites it anyway.
        }
    }

    /** Current time in UTC, without fractions of a second, for tidier timestamps. */
    private static Instant now() {
        return Instant.now().truncatedTo(ChronoUnit.SECONDS);
    }

    // ---------------------------------------------------------------------
    // Custom exceptions. The controller turns each one into an HTTP error response.
    // ---------------------------------------------------------------------

    /** No course exists with the requested ID. Becomes 404 Not Found. */
    public static class CourseNotFoundException extends RuntimeException {
        public CourseNotFoundException(long id) {
            super("Course with id " + id + " not found");
        }
    }

    /** courses.json could not be read or written. Becomes 500 Internal Server Error. */
    public static class StorageException extends RuntimeException {
        public StorageException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
