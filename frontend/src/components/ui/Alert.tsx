import React from "react";
import { AlertCircle, CheckCircle2, Info, X } from "lucide-react";

type AlertVariant = "error" | "success" | "info";

const STYLES: Record<AlertVariant, { container: string; icon: React.ReactNode }> = {
  error: {
    container: "bg-rose-50 border-rose-200 text-rose-800",
    icon: <AlertCircle className="h-4 w-4 shrink-0 text-rose-600" />,
  },
  success: {
    container: "bg-emerald-50 border-emerald-200 text-emerald-800",
    icon: <CheckCircle2 className="h-4 w-4 shrink-0 text-emerald-600" />,
  },
  info: {
    container: "bg-indigo-50 border-indigo-200 text-indigo-800",
    icon: <Info className="h-4 w-4 shrink-0 text-indigo-600" />,
  },
};

export function Alert({
  variant = "info",
  message,
  onClose,
}: {
  variant?: AlertVariant;
  message: string;
  onClose?: () => void;
}) {
  const style = STYLES[variant];
  return (
    <div
      role="alert"
      className={`flex items-start justify-between gap-3 rounded-xl border px-4 py-3 text-sm ${style.container}`}
    >
      <div className="flex items-start gap-2.5">
        <span className="mt-0.5">{style.icon}</span>
        <span>{message}</span>
      </div>
      {onClose && (
        <button
          type="button"
          onClick={onClose}
          aria-label="Dismiss message"
          className="rounded-md p-0.5 opacity-70 hover:opacity-100 transition"
        >
          <X className="h-4 w-4" />
        </button>
      )}
    </div>
  );
}
