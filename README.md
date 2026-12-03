# MyDocs RSA

**A mobile application for submitting documents, tracking officer reviews and downloading stamped verification copies.**

MyDocs RSA is a software engineering project built with React Native, Expo, Java Spring Boot and MySQL. It brings document submission, reviewer feedback and account administration into one system.

The project was inspired by the paperwork involved in preparing documents for activities such as job applications. Users can follow their requests in the app, while officers review submissions and administrators manage accounts.

> **Project status:** Working local prototype, demonstrated on Android through Expo Go. Public hosting and production readiness checks remain future work. MyDocs RSA is an academic project and is not connected to SAPS or government verification services. Its approval stamp records an application review; it does not establish official legal certification or prove a document's authenticity.

## Features

### Users

- Register an account, then log in with their credentials.
- Receive a registration email and request a password reset by email.
- Submit PDF, JPG, JPEG or PNG documents for review.
- Select a document category, including **Other** with a description.
- Track request progress and read rejection or resubmission feedback.
- View issued digital credentials and download an approved document as a stamped PDF.

### Officers

- View pending requests and submissions under review.
- Review uploaded documents and record decisions.
- Approve or reject requests, or request more information.

### Administrators

- View users, officers, requests and digital credentials.
- Change account roles and activate or deactivate accounts.
- Monitor document activity through the administration dashboard.

The application uses the roles `USER`, `POLICE_OFFICER` and `ADMIN`.

## Document review workflow

1. A user registers, logs in and submits a document.
2. An officer reviews the request and records an outcome.
3. The user checks the updated status and any feedback.
4. An approved request can produce a digital credential.
5. The document owner downloads a PDF containing the verification stamp and QR code.
6. A recipient scans the QR code to check the credential's current record status.

The stamp contains reviewer details, issue and expiry dates, a verification code and a QR code. The public verification page shows record status without exposing the original document or the user's name.

**Verification limits:** A valid QR record does not prove that someone has not altered a downloaded copy. The current PDF is not cryptographically signed. Downloads also require the stored original file to remain available.

## Technology stack

| Area | Technologies |
| --- | --- |
| Mobile interface | React Native, Expo, TypeScript, Expo Router |
| API and business logic | Java 17, Spring Boot |
| Authentication | Spring Security, JWT, BCrypt password hashing |
| Database | MySQL, Spring Data JPA, Hibernate |
| Email | Spring Mail with Gmail SMTP |
| PDF generation | Apache PDFBox |
| QR generation | ZXing |
| Build and checks | npm, Maven Wrapper, ESLint, TypeScript, JUnit |

Dependency versions are defined in [`package.json`](package.json) and [`backend/pom.xml`](backend/pom.xml). Use the committed lockfile when installing frontend dependencies.

## Architecture

```mermaid
flowchart TD
    Mobile[Mobile app] --> API[Spring Boot REST API]
    Browser[QR verification page] --> API
    API --> DB[(MySQL records)]
    API --> Files[Document file storage]
    API --> Mail[SMTP email service]
    API --> PDF[PDF and QR generation]
```

The mobile app communicates with the backend rather than connecting directly to MySQL. The backend handles authentication, permission checks, review decisions and PDF generation. MySQL holds structured records; uploaded document files live separately on disk.

## Project structure

| Location | Purpose |
| --- | --- |
| `app/` | Expo Router screens, including authentication and role-specific areas |
| `components/` | Shared interface components |
| `context/` | Authentication and shared application state |
| `constants/` | API configuration, colours and theme constants |
| `lib/` | API requests, storage helpers and validation |
| `hooks/` | Reusable React hooks |
| `assets/` | Images and other app assets |
| `backend/src/main/java/` | Controllers, services, entities, repositories and security |
| `backend/src/main/resources/` | Backend configuration |
| `backend/src/test/` | Backend tests |
| `database/` | SQL resources |
| `postman/` | API testing resources |

## Running locally

These instructions use **Windows PowerShell**, a local MySQL server and a physical Android phone. Run the backend and frontend in separate terminals.

### 1. Prerequisites

- Git.
- Node.js and npm compatible with the Expo version in `package.json`.
- Java JDK 17, with `JAVA_HOME` pointing to the JDK.
- MySQL 8 and a database account with permissions on the development database.
- An Android phone with an Expo Go version compatible with the project, or a compatible development build.
- A configured SMTP sender account for registration and password-reset emails.

Maven is provided through the wrapper in `backend/`.

### 2. Clone and install

```powershell
git clone https://github.com/motsoenengsechaba-blip/MyDocsRSA.git
cd MyDocsRSA
npm ci
```

### 3. Create the development database

Start MySQL and run this in MySQL Workbench or a MySQL client:

```sql
CREATE DATABASE IF NOT EXISTS document_verification
    CHARACTER SET utf8mb4
    COLLATE utf8mb4_unicode_ci;
```

The current development configuration uses `spring.jpa.hibernate.ddl-auto=update`, allowing Hibernate to create or update tables from the entity mappings when the backend starts. The database account must have the necessary schema permissions. Do not treat automatic schema updates as a production migration strategy.

### 4. Configure backend settings

Supply database and email credentials through environment variables. In `backend/src/main/resources/application.properties`, ensure these settings use the following mappings. Update existing entries rather than adding duplicates:

```properties
spring.datasource.url=${SPRING_DATASOURCE_URL}
spring.datasource.username=${SPRING_DATASOURCE_USERNAME}
spring.datasource.password=${SPRING_DATASOURCE_PASSWORD}

spring.mail.username=${SPRING_MAIL_USERNAME}
spring.mail.password=${SPRING_MAIL_PASSWORD}

app.jwt.secret=${JWT_SECRET}
app.public-base-url=${APP_PUBLIC_BASE_URL:}

server.address=0.0.0.0
server.port=8080
```

Keep the existing MySQL driver, SMTP host, SMTP port and TLS settings. The Gmail configuration uses `smtp.gmail.com`, port `587`, authentication and STARTTLS.

`APP_PUBLIC_BASE_URL` sets the address encoded in new PDF QR codes. Without a configured base URL, the verified-copy service encodes the verification code alone rather than a browser link.

### 5. Start the backend

Connect the laptop and phone to the same trusted Wi-Fi network. Run `ipconfig` and find the laptop's **Wi-Fi IPv4 address**.

In the following example, replace `192.168.1.20` with that address and enter your own SMTP sender email when prompted:

```powershell
cd backend

$env:SPRING_DATASOURCE_URL = "jdbc:mysql://127.0.0.1:3306/document_verification"
$dbLogin = Get-Credential -Message "Enter your local MySQL credentials"
if ($null -eq $dbLogin) { throw "Database credential entry cancelled." }
$env:SPRING_DATASOURCE_USERNAME = $dbLogin.UserName
$env:SPRING_DATASOURCE_PASSWORD = $dbLogin.GetNetworkCredential().Password

$env:SPRING_MAIL_USERNAME = (Read-Host "Enter your Gmail sender address").Trim()
$mailLogin = Get-Credential -UserName $env:SPRING_MAIL_USERNAME `
    -Message "Enter the Gmail app password for this sender"
if ($null -eq $mailLogin) { throw "Email credential entry cancelled." }
$env:SPRING_MAIL_PASSWORD = $mailLogin.GetNetworkCredential().Password -replace '\s', ''

if (-not $env:JWT_SECRET) {
    $jwtBytes = New-Object byte[] 64
    $rng = [System.Security.Cryptography.RandomNumberGenerator]::Create()
    $rng.GetBytes($jwtBytes)
    $rng.Dispose()
    $env:JWT_SECRET = [Convert]::ToBase64String($jwtBytes)
}

$env:APP_PUBLIC_BASE_URL = "http://192.168.1.20:8080"

.\mvnw.cmd spring-boot:run
```

Leave this terminal running. Variables set with `$env:` apply to that terminal and the processes it starts. A new terminal needs its own configuration. Changing the JWT secret invalidates existing tokens, requiring users to log in again.

For this Gmail SMTP setup, use a Google-generated **app password**, not the normal Gmail account password. App passwords require 2-Step Verification. See [Google's app-password instructions](https://support.google.com/accounts/answer/185833).

The frontend `.env` file does **not** automatically configure Spring Boot.

### 6. Start the mobile app

In the project root, create a local `.env` file beside `package.json`:

```dotenv
EXPO_PUBLIC_API_URL=http://192.168.1.20:8080
```

Use the same laptop address as the backend QR base URL. In a second terminal, from the project root:

```powershell
npx expo start --clear --lan
```

Open the project in Expo Go using the QR code shown by Expo. Keep both terminals running while testing.

For an Android Studio emulator, the backend address is usually `http://10.0.2.2:8080`. A browser running on the backend computer can use `http://localhost:8080`. On a physical phone, `localhost` refers to the phone itself.

`EXPO_PUBLIC_` variables are visible in the application bundle. Use them for the API address, never for database passwords, SMTP credentials or JWT signing secrets. See [Expo environment-variable documentation](https://docs.expo.dev/guides/environment-variables/).

### 7. Prepare demonstration accounts

Register separate test accounts for each role. Public registration creates ordinary users. Provision the first administrator through a controlled local database change, then use the administrator interface to assign staff roles. There are no shared default administrator credentials documented here.

Use fictional sample documents for demonstrations. Log out and back in after changing an account's role.

## Useful API routes

This is a selected route list, not a complete API specification. Protected API requests use `Authorization: Bearer <token>` and remain subject to role and ownership checks.

| Method | Route | Purpose |
| --- | --- | --- |
| POST | `/api/auth/register` | Register an account |
| POST | `/api/auth/login` | Authenticate |
| POST | `/api/auth/forgot-password` | Request a password-reset email |
| POST | `/api/auth/reset-password` | Submit a reset code and new password |
| POST | `/api/certification/requests` | Submit a document review request |
| GET | `/api/certification/requests/me` | View the current user's requests |
| GET | `/api/certification/requests/pending` | View the staff review queue |
| PUT | `/api/certification/requests/{id}/approve` | Approve a request |
| PUT | `/api/certification/requests/{id}/reject` | Reject a request |
| GET | `/api/certification/credentials/me` | View the current user's credentials |
| GET | `/api/documents/{id}/verified-copy` | Download the owner's stamped PDF |
| GET | `/verify/{code}` | Open the public credential-status page |
| GET | `/api/admin/users` | View accounts as an administrator |
| PUT | `/api/admin/users/{id}/role` | Change an account's role |
| PUT | `/api/admin/users/{id}/active` | Activate or deactivate an account |

## Testing

Run frontend checks from the project root:

```powershell
npm run typecheck
npm run lint
```

Run backend tests from `backend/`:

```powershell
.\mvnw.cmd test
```

The application-context smoke test is opt-in because it starts the application with a real database connection. To enable it against a configured **development** database:

```powershell
$env:RUN_DB_TESTS = "true"
.\mvnw.cmd test
Remove-Item Env:RUN_DB_TESTS
```

Manual testing has covered the principal Android workflows through Expo Go. That does not establish production readiness or guarantee email delivery in every environment. Run the latest tests before reporting results for a particular commit.

Recommended checks before release include another user's document access, staff-only API restrictions, expired reset codes, invalid uploads, unavailable networks and the installed Android build.

## Troubleshooting

| Problem | What to check |
| --- | --- |
| App cannot reach the backend | Backend is running on port 8080; API URL uses the laptop's current IP; both devices can communicate; Java and Node.js are allowed through the firewall on the trusted network. |
| Connection fails on venue Wi-Fi | Some networks isolate devices. Use a tested hotspot or another network that permits communication. An Expo tunnel alone does not expose the Spring Boot API. |
| QR code opens the wrong address | Update `APP_PUBLIC_BASE_URL`, restart the backend and download a newly generated PDF. Existing PDFs retain their old QR codes. |
| QR contains only a code | Configure the `app.public-base-url` mapping and the `APP_PUBLIC_BASE_URL` environment variable. |
| Welcome or reset email fails | Check the SMTP sender, app password and TLS configuration in the terminal that starts Java. `Authentication failed` indicates an SMTP authentication problem. |
| Registration succeeds without an email | Check backend email logs. Restarting does not automatically resend a failed welcome email. |
| MySQL connection fails | Confirm the MySQL service is running, the database exists and credentials match the development instance. |
| Upload fails | Use a readable PDF, JPG, JPEG or PNG below the configured size limit. File validation caps uploads at 10 MB; multipart overhead can make the effective request limit slightly lower. |
| Downloaded document is missing | Preserve document file storage as well as the database. The service resolves `document-storage` relative to the backend process working directory. |

## Deployment and future work

The current local setup depends on the laptop running MySQL, Spring Boot and, for Expo Go, the development server. Public deployment is planned separately.

Before distributing the application for independent use:

- Host the backend at a stable HTTPS address.
- Configure a hosted database and persistent document storage with backups.
- Set the mobile API URL and QR verification base URL to the hosted service.
- Verify email delivery from the hosting environment.
- Build and test the Android application against that environment.
- Complete security, failure-case and user acceptance testing.

Potential improvements include detailed audit history, cryptographic PDF signatures, notifications and corporate document approval workflows with multiple reviewers.

## Configuration and data handling

Keep passwords, signing secrets, local `.env` files, uploaded documents and database exports out of Git. Commit configuration examples with placeholders instead. If a credential has been exposed, revoke or rotate it rather than relying only on deleting the text from the latest commit.

The prototype includes password hashing, token-based authentication, access checks and upload validation. These controls should be reviewed and tested before handling real sensitive documents in a public deployment.

## Feedback

Bug reports and suggestions are welcome through [GitHub Issues](https://github.com/motsoenengsechaba-blip/MyDocsRSA/issues). Include the steps to reproduce, the expected result and relevant error messages. Remove credentials, tokens and personal document data before sharing logs or screenshots.
