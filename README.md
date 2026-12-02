# Smart Library Management System

Full-stack library management portal built with **Java 21 + Spring Boot 4.2**, **Supabase PostgreSQL**, and **Next.js + React + TypeScript + Tailwind CSS**.

## Project Structure

- `backend/` — Spring Boot 4.2 REST API (`com.smartlibrary.backend`) with HTTP Basic authentication, role-based access (`ADMIN`, `LIBRARIAN`, `STUDENT`), Spring Data JPA, BCrypt password hashing, overdue fine calculation, and scheduled/on-demand Spring Boot Mail notifications.
- `database/` — Ordered PostgreSQL SQL migrations (`001` through `005`) for Supabase.
- `frontend/` — Next.js App Router + TypeScript + Tailwind CSS portal with landing page, login page, and role-protected dashboards (`/admin`, `/librarian`, `/student`).

## Database Setup (Supabase PostgreSQL)

Execute the SQL migrations in order inside the **Supabase Dashboard -> SQL Editor**:

1. `database/001_create_users_table.sql`
2. `database/002_create_books_table.sql`
3. `database/003_create_borrowings_table.sql`
4. `database/004_create_reservations_table.sql`
5. `database/005_create_fines_and_notifications.sql`

## Backend Setup

1. Configure environment variables (see `backend/.env.example`):
   - `SUPABASE_DB_URL`, `SUPABASE_DB_USERNAME`, `SUPABASE_DB_PASSWORD`
   - `INITIAL_ADMIN_NAME`, `INITIAL_ADMIN_EMAIL`, `INITIAL_ADMIN_PASSWORD` (used on startup only if no `ADMIN` account exists)
   - Optional SMTP settings: `MAIL_HOST`, `MAIL_PORT`, `MAIL_USERNAME`, `MAIL_PASSWORD`, `MAIL_FROM`
   - Optional fine/notification settings: `FINE_DAILY_RATE` (default `5.00`), `NOTIFICATION_DUE_SOON_DAYS` (default `2`)
2. Build and test:
   ```powershell
   cd backend
   mvn -B clean package
   java -jar target\backend-0.0.1-SNAPSHOT.jar
   ```

## Frontend Setup

1. Copy `frontend/.env.example` to `frontend/.env.local` and confirm `NEXT_PUBLIC_API_BASE_URL=http://localhost:8080`.
2. Install dependencies and run:
   ```powershell
   cd frontend
   npm.cmd install
   npm.cmd run dev
   ```
   Open `http://localhost:3000`.
