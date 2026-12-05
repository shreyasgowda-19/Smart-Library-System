"use client";

export interface RazorpaySuccessPayload {
  razorpay_payment_id: string;
  razorpay_order_id: string;
  razorpay_signature: string;
}

export interface RazorpayFailurePayload {
  error?: {
    code?: string;
    description?: string;
    source?: string;
    step?: string;
    reason?: string;
    metadata?: {
      order_id?: string;
      payment_id?: string;
    };
  };
}

export interface RazorpayCheckoutOptions {
  key: string;
  amount: number;
  currency: string;
  name: string;
  description: string;
  order_id: string;
  prefill?: {
    name?: string;
    email?: string;
  };
  notes?: Record<string, string>;
  theme?: {
    color?: string;
  };
  modal?: {
    ondismiss?: () => void;
    escape?: boolean;
    backdropclose?: boolean;
  };
  handler: (response: RazorpaySuccessPayload) => void;
}

export interface RazorpayCheckoutInstance {
  open: () => void;
  on: (event: "payment.failed", handler: (response: RazorpayFailurePayload) => void) => void;
}

export interface RazorpayConstructor {
  new (options: RazorpayCheckoutOptions): RazorpayCheckoutInstance;
}

declare global {
  interface Window {
    Razorpay?: RazorpayConstructor;
  }
}

const RAZORPAY_CHECKOUT_SCRIPT_URL = "https://checkout.razorpay.com/v1/checkout.js";
const SCRIPT_LOAD_TIMEOUT_MS = 15_000;

let activeLoadPromise: Promise<RazorpayConstructor> | null = null;

export function isTestModeRazorpayKey(keyId: string | null | undefined): boolean {
  return typeof keyId === "string" && keyId.trim().startsWith("rzp_test_");
}

export function loadRazorpayCheckoutScript(): Promise<RazorpayConstructor> {
  if (typeof window === "undefined" || typeof document === "undefined") {
    return Promise.reject(new Error("Razorpay Checkout can only be loaded in a browser environment."));
  }

  if (typeof window.Razorpay === "function") {
    return Promise.resolve(window.Razorpay);
  }

  if (activeLoadPromise) {
    return activeLoadPromise;
  }

  activeLoadPromise = new Promise<RazorpayConstructor>((resolve, reject) => {
    const failLoad = (message: string, element?: HTMLScriptElement) => {
      activeLoadPromise = null;
      if (element && element.dataset.razorpayCheckout === "true" && !window.Razorpay) {
        element.remove();
      }
      reject(new Error(message));
    };

    const existingScript = document.querySelector<HTMLScriptElement>(
      'script[data-razorpay-checkout="true"]'
    );
    if (existingScript) {
      if (typeof window.Razorpay === "function") {
        resolve(window.Razorpay);
        return;
      }
      existingScript.remove();
    }

    const script = document.createElement("script");
    script.src = RAZORPAY_CHECKOUT_SCRIPT_URL;
    script.async = true;
    script.dataset.razorpayCheckout = "true";

    const timeoutId = window.setTimeout(() => {
      failLoad("Timed out loading Razorpay Checkout SDK. Check your internet connection and retry.", script);
    }, SCRIPT_LOAD_TIMEOUT_MS);

    script.onload = () => {
      window.clearTimeout(timeoutId);
      if (typeof window.Razorpay === "function") {
        resolve(window.Razorpay);
      } else {
        failLoad("Razorpay Checkout SDK loaded unexpectedly without exposing window.Razorpay.", script);
      }
    };

    script.onerror = () => {
      window.clearTimeout(timeoutId);
      failLoad("Unable to load Razorpay Checkout SDK. Ensure checkout.razorpay.com is reachable.", script);
    };

    document.head.appendChild(script);
  });

  return activeLoadPromise;
}
