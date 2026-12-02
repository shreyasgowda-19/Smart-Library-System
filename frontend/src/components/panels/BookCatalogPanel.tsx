"use client";

import React, { useState } from "react";
import { BookmarkPlus, Pencil, Plus, Search, Trash2 } from "lucide-react";
import { booksApi, getErrorMessage, reservationsApi } from "@/lib/api-client";
import type { BookResponse, ReservationResponse } from "@/types/library";
import { Alert } from "@/components/ui/Alert";
import { Badge } from "@/components/ui/Badge";

interface BookCatalogPanelProps {
  authHeader: string;
  books: BookResponse[];
  canManage: boolean;
  canReserve?: boolean;
  onBooksChanged: () => Promise<void>;
  onReservationCreated?: (reservation: ReservationResponse) => Promise<void> | void;
}

interface BookFormState {
  title: string;
  author: string;
  isbn: string;
  publisher: string;
  category: string;
  totalCopies: string;
  availableCopies: string;
}

const EMPTY_FORM: BookFormState = {
  title: "",
  author: "",
  isbn: "",
  publisher: "",
  category: "",
  totalCopies: "1",
  availableCopies: "1",
};

export function BookCatalogPanel({
  authHeader,
  books,
  canManage,
  canReserve = false,
  onBooksChanged,
  onReservationCreated,
}: BookCatalogPanelProps) {
  const [searchQuery, setSearchQuery] = useState("");
  const [availableOnly, setAvailableOnly] = useState(false);
  const [displayedBooks, setDisplayedBooks] = useState<BookResponse[] | null>(null);
  const [searching, setSearching] = useState(false);

  const [showForm, setShowForm] = useState(false);
  const [editingBook, setEditingBook] = useState<BookResponse | null>(null);
  const [form, setForm] = useState<BookFormState>(EMPTY_FORM);

  const [submitting, setSubmitting] = useState(false);
  const [reservingBookId, setReservingBookId] = useState<number | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [success, setSuccess] = useState<string | null>(null);

  const activeList = displayedBooks ?? books;

  const handleSearch = async (event: React.FormEvent) => {
    event.preventDefault();
    setError(null);
    const trimmed = searchQuery.trim();
    if (!trimmed) {
      setDisplayedBooks(null);
      setAvailableOnly(false);
      return;
    }

    setSearching(true);
    try {
      const results = await booksApi.search(authHeader, trimmed);
      setDisplayedBooks(availableOnly ? results.filter((b) => b.availableCopies > 0) : results);
    } catch (err) {
      setError(getErrorMessage(err, "Unable to search books."));
    } finally {
      setSearching(false);
    }
  };

  const handleToggleAvailable = async () => {
    setError(null);
    const nextValue = !availableOnly;
    setAvailableOnly(nextValue);

    if (!nextValue && !searchQuery.trim()) {
      setDisplayedBooks(null);
      return;
    }

    setSearching(true);
    try {
      if (searchQuery.trim()) {
        const results = await booksApi.search(authHeader, searchQuery.trim());
        setDisplayedBooks(nextValue ? results.filter((b) => b.availableCopies > 0) : results);
      } else if (nextValue) {
        const results = await booksApi.getAvailable(authHeader);
        setDisplayedBooks(results);
      }
    } catch (err) {
      setError(getErrorMessage(err, "Unable to filter available books."));
    } finally {
      setSearching(false);
    }
  };

  const resetFilters = () => {
    setSearchQuery("");
    setAvailableOnly(false);
    setDisplayedBooks(null);
    setError(null);
  };

  const openCreateForm = () => {
    setEditingBook(null);
    setForm(EMPTY_FORM);
    setShowForm(true);
    setError(null);
  };

  const openEditForm = (book: BookResponse) => {
    setEditingBook(book);
    setForm({
      title: book.title,
      author: book.author,
      isbn: book.isbn,
      publisher: book.publisher ?? "",
      category: book.category ?? "",
      totalCopies: String(book.totalCopies),
      availableCopies: String(book.availableCopies),
    });
    setShowForm(true);
    setError(null);
  };

  const handleSaveBook = async (event: React.FormEvent) => {
    event.preventDefault();
    setError(null);
    setSuccess(null);

    const total = Number.parseInt(form.totalCopies, 10);
    const available = Number.parseInt(form.availableCopies, 10);

    if (!form.title.trim() || !form.author.trim() || !form.isbn.trim()) {
      setError("Title, author, and ISBN are required.");
      return;
    }
    if (!Number.isInteger(total) || total < 1) {
      setError("Total copies must be at least 1.");
      return;
    }
    if (!Number.isInteger(available) || available < 0 || available > total) {
      setError("Available copies must be between 0 and total copies.");
      return;
    }

    const payload = {
      title: form.title.trim(),
      author: form.author.trim(),
      isbn: form.isbn.trim(),
      publisher: form.publisher.trim() || undefined,
      category: form.category.trim() || undefined,
      totalCopies: total,
      availableCopies: available,
    };

    setSubmitting(true);
    try {
      if (editingBook) {
        const updated = await booksApi.update(authHeader, editingBook.id, payload);
        setSuccess(`Updated "${updated.title}".`);
      } else {
        const created = await booksApi.create(authHeader, payload);
        setSuccess(`Added "${created.title}" to catalog.`);
      }
      setShowForm(false);
      setEditingBook(null);
      setForm(EMPTY_FORM);
      setDisplayedBooks(null);
      await onBooksChanged();
    } catch (err) {
      setError(getErrorMessage(err, "Unable to save book."));
    } finally {
      setSubmitting(false);
    }
  };

  const handleDeleteBook = async (book: BookResponse) => {
    setError(null);
    setSuccess(null);
    try {
      await booksApi.remove(authHeader, book.id);
      setSuccess(`Deleted "${book.title}".`);
      setDisplayedBooks(null);
      await onBooksChanged();
    } catch (err) {
      setError(getErrorMessage(err, "Unable to delete book."));
    }
  };

  const handleReserve = async (book: BookResponse) => {
    setError(null);
    setSuccess(null);
    setReservingBookId(book.id);
    try {
      const reservation = await reservationsApi.create(authHeader, { bookId: book.id });
      setSuccess(
        `Reserved "${reservation.bookTitle}" (Reservation #${reservation.id}, expires ${reservation.expiryDate}).`
      );
      if (onReservationCreated) {
        await onReservationCreated(reservation);
      }
    } catch (err) {
      setError(getErrorMessage(err, "Unable to reserve book."));
    } finally {
      setReservingBookId(null);
    }
  };

  return (
    <div className="space-y-6">
      {error && <Alert variant="error" message={error} onClose={() => setError(null)} />}
      {success && <Alert variant="success" message={success} onClose={() => setSuccess(null)} />}

      <div className="flex flex-col gap-3 md:flex-row md:items-center md:justify-between">
        <form onSubmit={handleSearch} className="flex flex-1 flex-wrap items-center gap-2">
          <div className="relative flex-1 min-w-[220px] max-w-md">
            <Search className="pointer-events-none absolute left-3 top-1/2 h-4 w-4 -translate-y-1/2 text-slate-400" />
            <input
              type="search"
              aria-label="Search books by title, author, or ISBN"
              value={searchQuery}
              onChange={(e) => setSearchQuery(e.target.value)}
              placeholder="Search by title, author, or ISBN..."
              className="w-full rounded-xl border border-slate-300 bg-white py-2 pl-9 pr-3 text-sm focus:border-indigo-500 focus:outline-none focus:ring-2 focus:ring-indigo-500/20"
            />
          </div>
          <button
            type="submit"
            disabled={searching}
            className="rounded-xl bg-slate-900 px-4 py-2 text-sm font-medium text-white hover:bg-slate-800 disabled:opacity-60"
          >
            {searching ? "Searching..." : "Search"}
          </button>
          <button
            type="button"
            onClick={handleToggleAvailable}
            className={`rounded-xl border px-3.5 py-2 text-sm font-medium transition ${
              availableOnly
                ? "border-emerald-300 bg-emerald-50 text-emerald-800"
                : "border-slate-200 bg-white text-slate-700 hover:bg-slate-50"
            }`}
          >
            Available Only
          </button>
          {(displayedBooks !== null || searchQuery || availableOnly) && (
            <button
              type="button"
              onClick={resetFilters}
              className="rounded-xl border border-slate-200 bg-white px-3 py-2 text-sm text-slate-600 hover:bg-slate-50"
            >
              Reset
            </button>
          )}
        </form>

        {canManage && (
          <button
            type="button"
            onClick={() => (showForm ? setShowForm(false) : openCreateForm())}
            className="inline-flex items-center gap-2 self-start rounded-xl bg-indigo-600 px-4 py-2 text-sm font-semibold text-white shadow-sm hover:bg-indigo-700 transition"
          >
            <Plus className={`h-4 w-4 ${showForm ? "rotate-45" : ""}`} />
            <span>{showForm ? "Close Form" : "Add Book"}</span>
          </button>
        )}
      </div>

      {canManage && showForm && (
        <form
          onSubmit={handleSaveBook}
          className="rounded-2xl border border-slate-200 bg-white p-6 shadow-sm space-y-4"
        >
          <h3 className="text-base font-semibold text-slate-900">
            {editingBook ? `Edit Book #${editingBook.id}` : "Add New Book"}
          </h3>
          <div className="grid grid-cols-1 gap-4 sm:grid-cols-2 lg:grid-cols-3">
            <div>
              <label htmlFor="book-title" className="block text-xs font-semibold text-slate-700">
                Title *
              </label>
              <input
                id="book-title"
                type="text"
                required
                maxLength={200}
                value={form.title}
                onChange={(e) => setForm({ ...form, title: e.target.value })}
                className="mt-1.5 w-full rounded-xl border border-slate-300 px-3.5 py-2 text-sm focus:border-indigo-500 focus:outline-none focus:ring-2 focus:ring-indigo-500/20"
              />
            </div>

            <div>
              <label htmlFor="book-author" className="block text-xs font-semibold text-slate-700">
                Author *
              </label>
              <input
                id="book-author"
                type="text"
                required
                maxLength={120}
                value={form.author}
                onChange={(e) => setForm({ ...form, author: e.target.value })}
                className="mt-1.5 w-full rounded-xl border border-slate-300 px-3.5 py-2 text-sm focus:border-indigo-500 focus:outline-none focus:ring-2 focus:ring-indigo-500/20"
              />
            </div>

            <div>
              <label htmlFor="book-isbn" className="block text-xs font-semibold text-slate-700">
                ISBN *
              </label>
              <input
                id="book-isbn"
                type="text"
                required
                maxLength={20}
                value={form.isbn}
                onChange={(e) => setForm({ ...form, isbn: e.target.value })}
                className="mt-1.5 w-full rounded-xl border border-slate-300 px-3.5 py-2 text-sm focus:border-indigo-500 focus:outline-none focus:ring-2 focus:ring-indigo-500/20"
              />
            </div>

            <div>
              <label htmlFor="book-publisher" className="block text-xs font-semibold text-slate-700">
                Publisher
              </label>
              <input
                id="book-publisher"
                type="text"
                maxLength={120}
                value={form.publisher}
                onChange={(e) => setForm({ ...form, publisher: e.target.value })}
                className="mt-1.5 w-full rounded-xl border border-slate-300 px-3.5 py-2 text-sm focus:border-indigo-500 focus:outline-none focus:ring-2 focus:ring-indigo-500/20"
              />
            </div>

            <div>
              <label htmlFor="book-category" className="block text-xs font-semibold text-slate-700">
                Category
              </label>
              <input
                id="book-category"
                type="text"
                maxLength={80}
                value={form.category}
                onChange={(e) => setForm({ ...form, category: e.target.value })}
                className="mt-1.5 w-full rounded-xl border border-slate-300 px-3.5 py-2 text-sm focus:border-indigo-500 focus:outline-none focus:ring-2 focus:ring-indigo-500/20"
              />
            </div>

            <div className="grid grid-cols-2 gap-3">
              <div>
                <label htmlFor="book-total" className="block text-xs font-semibold text-slate-700">
                  Total *
                </label>
                <input
                  id="book-total"
                  type="number"
                  min={1}
                  required
                  value={form.totalCopies}
                  onChange={(e) => setForm({ ...form, totalCopies: e.target.value })}
                  className="mt-1.5 w-full rounded-xl border border-slate-300 px-3 py-2 text-sm focus:border-indigo-500 focus:outline-none focus:ring-2 focus:ring-indigo-500/20"
                />
              </div>
              <div>
                <label htmlFor="book-available" className="block text-xs font-semibold text-slate-700">
                  Available *
                </label>
                <input
                  id="book-available"
                  type="number"
                  min={0}
                  required
                  value={form.availableCopies}
                  onChange={(e) => setForm({ ...form, availableCopies: e.target.value })}
                  className="mt-1.5 w-full rounded-xl border border-slate-300 px-3 py-2 text-sm focus:border-indigo-500 focus:outline-none focus:ring-2 focus:ring-indigo-500/20"
                />
              </div>
            </div>
          </div>

          <div className="flex justify-end gap-3 pt-2">
            <button
              type="button"
              onClick={() => {
                setShowForm(false);
                setEditingBook(null);
              }}
              className="rounded-xl border border-slate-200 px-4 py-2 text-sm font-medium text-slate-700 hover:bg-slate-50"
            >
              Cancel
            </button>
            <button
              type="submit"
              disabled={submitting}
              className="rounded-xl bg-indigo-600 px-5 py-2 text-sm font-semibold text-white hover:bg-indigo-700 disabled:opacity-60"
            >
              {submitting ? "Saving..." : editingBook ? "Update Book" : "Save Book"}
            </button>
          </div>
        </form>
      )}

      <div className="overflow-hidden rounded-2xl border border-slate-200 bg-white shadow-sm">
        <div className="overflow-x-auto">
          <table className="min-w-full divide-y divide-slate-200 text-left text-sm">
            <thead className="bg-slate-50 text-xs font-semibold uppercase tracking-wider text-slate-500">
              <tr>
                <th className="px-4 py-3.5">Book</th>
                <th className="px-4 py-3.5">Author</th>
                <th className="px-4 py-3.5">ISBN</th>
                <th className="px-4 py-3.5">Category</th>
                <th className="px-4 py-3.5">Availability</th>
                {(canManage || canReserve) && <th className="px-4 py-3.5 text-right">Actions</th>}
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-100">
              {activeList.length === 0 ? (
                <tr>
                  <td
                    colSpan={canManage || canReserve ? 6 : 5}
                    className="px-4 py-8 text-center text-slate-500"
                  >
                    No books found.
                  </td>
                </tr>
              ) : (
                activeList.map((book) => (
                  <tr key={book.id} className="hover:bg-slate-50/70">
                    <td className="px-4 py-3">
                      <p className="font-semibold text-slate-900">{book.title}</p>
                      {book.publisher && (
                        <p className="text-xs text-slate-500">{book.publisher}</p>
                      )}
                    </td>
                    <td className="px-4 py-3 text-slate-700">{book.author}</td>
                    <td className="px-4 py-3 font-mono text-xs text-slate-600">{book.isbn}</td>
                    <td className="px-4 py-3">
                      {book.category ? (
                        <Badge variant="neutral">{book.category}</Badge>
                      ) : (
                        <span className="text-xs text-slate-400">—</span>
                      )}
                    </td>
                    <td className="px-4 py-3">
                      <Badge variant={book.availableCopies > 0 ? "success" : "danger"}>
                        {book.availableCopies} / {book.totalCopies} available
                      </Badge>
                    </td>
                    {(canManage || canReserve) && (
                      <td className="px-4 py-3 text-right">
                        <div className="inline-flex items-center gap-2">
                          {canManage && (
                            <>
                              <button
                                type="button"
                                onClick={() => openEditForm(book)}
                                className="inline-flex items-center gap-1 rounded-lg border border-slate-200 px-2.5 py-1.5 text-xs font-medium text-slate-700 hover:bg-slate-100"
                              >
                                <Pencil className="h-3.5 w-3.5" />
                                <span>Edit</span>
                              </button>
                              <button
                                type="button"
                                onClick={() => handleDeleteBook(book)}
                                className="inline-flex items-center gap-1 rounded-lg border border-rose-200 px-2.5 py-1.5 text-xs font-medium text-rose-700 hover:bg-rose-50"
                              >
                                <Trash2 className="h-3.5 w-3.5" />
                                <span>Delete</span>
                              </button>
                            </>
                          )}
                          {canReserve && (
                            <button
                              type="button"
                              disabled={reservingBookId === book.id}
                              onClick={() => handleReserve(book)}
                              className="inline-flex items-center gap-1.5 rounded-lg bg-indigo-600 px-3 py-1.5 text-xs font-semibold text-white hover:bg-indigo-700 disabled:opacity-60"
                            >
                              <BookmarkPlus className="h-3.5 w-3.5" />
                              <span>{reservingBookId === book.id ? "Reserving..." : "Reserve"}</span>
                            </button>
                          )}
                        </div>
                      </td>
                    )}
                  </tr>
                ))
              )}
            </tbody>
          </table>
        </div>
      </div>
    </div>
  );
}
