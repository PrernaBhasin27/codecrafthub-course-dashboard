# CodeCraftHub Course Dashboard

CodeCraftHub is a small learning platform for tracking the courses you plan to take. It is a Spring Boot application with a REST API and a single-page web dashboard. You can add courses, view them, edit them and delete them. Courses are stored in a JSON file, so there is no database to set up.

## Features

- Web dashboard at `/` for creating, editing and deleting courses
- REST API under `/api/courses` with full CRUD support
- Input validation with clear error messages
- Data saved to a local JSON file, written atomically through a temporary file

## Tech stack

- Java 21
- Spring Boot 4.2 (Spring Web MVC, Bean Validation)
- Jackson for JSON
- Plain HTML, CSS and JavaScript for the dashboard
- Maven for building

## Getting started

### Prerequisites

- JDK 21 or newer
- Maven 3.9 or newer

### Run the app

```bash
mvn spring-boot:run
```

Then open http://localhost:8080 in your browser.

To build a runnable JAR instead:

```bash
mvn clean package
java -jar target/codecrafthub-0.0.1-SNAPSHOT.jar
```

### Configuration

By default, courses are saved to `courses.json` in the folder you start the app from. If the file doesn't exist, the app creates it with an empty list when it starts. If the file exists but contains invalid JSON, the app refuses to start rather than overwrite your data. To use a different location, set `codecrafthub.data-file`:

```bash
mvn spring-boot:run -Dspring-boot.run.arguments=--codecrafthub.data-file=data/my-courses.json
```

`courses.json` is listed in `.gitignore`, so your local data is never committed.

## Course model

| Field         | Type   | Required | Notes                                              |
|---------------|--------|----------|----------------------------------------------------|
| `id`          | number | No       | Assigned by the server                             |
| `name`        | string | Yes      | Cannot be blank                                    |
| `description` | string | Yes      | Cannot be blank                                    |
| `target_date` | string | Yes      | Format `YYYY-MM-DD`                                |
| `status`      | string | Yes      | `Not Started`, `In Progress` or `Completed`        |
| `created_at`  | string | No       | Set by the server when the course is created (ISO 8601) |

Example:

```json
{
  "id": 1,
  "name": "Learn Spring Boot",
  "description": "Master Spring Boot development",
  "target_date": "2027-03-31",
  "status": "In Progress",
  "created_at": "2026-12-22T08:01:11Z"
}
```

## REST API

| Method   | Endpoint             | Description          | Success response              |
|----------|----------------------|----------------------|-------------------------------|
| `GET`    | `/api/courses`       | List all courses     | `200 OK` with an array        |
| `GET`    | `/api/courses/{id}`  | Get one course       | `200 OK`                      |
| `POST`   | `/api/courses`       | Create a course      | `201 Created` plus a `Location` header |
| `PUT`    | `/api/courses/{id}`  | Replace a course     | `200 OK`                      |
| `DELETE` | `/api/courses/{id}`  | Delete a course      | `204 No Content`              |

`PUT` replaces the whole course, so every required field must be sent again. `id` and `created_at` cannot be changed.

### Errors

- `400 Bad Request`: validation failed, the JSON is invalid, a field has the wrong format, or the id is not a whole number
- `404 Not Found`: no course has that id
- `500 Internal Server Error`: the data file could not be read or written

### Examples

```bash
# Create a course
curl -X POST http://localhost:8080/api/courses \
  -H "Content-Type: application/json" \
  -d '{"name":"Learn Spring Boot","description":"Master Spring Boot development","target_date":"2027-03-31","status":"Not Started"}'

# List all courses
curl http://localhost:8080/api/courses

# Update course 1
curl -X PUT http://localhost:8080/api/courses/1 \
  -H "Content-Type: application/json" \
  -d '{"name":"Learn Spring Boot","description":"Master Spring Boot development","target_date":"2027-03-31","status":"Completed"}'

# Delete course 1
curl -X DELETE http://localhost:8080/api/courses/1
```

## Project structure

```
src/main/java/com/codecrafthub/
├── CodeCraftHubApplication.java   # Application entry point
├── controller/CourseController.java  # REST endpoints and error handling
├── model/Course.java              # Course fields, validation rules and status values
└── service/CourseService.java     # Business logic and JSON file storage
src/main/resources/static/
└── index.html                     # Web dashboard
```

## License

This project is licensed under the MIT License. See [LICENSE](LICENSE) for details.
