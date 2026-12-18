import React from "react";
import { AlertCircle, CheckCircle2, Info, TriangleAlert, X } from "lucide-react";

const variants = {
  success: { Icon: CheckCircle2, colors: "border-emerald-200 bg-emerald-50 text-emerald-900" },
  error: { Icon: AlertCircle, colors: "border-red-200 bg-red-50 text-red-900" },
  warning: { Icon: TriangleAlert, colors: "border-amber-200 bg-amber-50 text-amber-900" },
  info: { Icon: Info, colors: "border-blue-200 bg-blue-50 text-blue-900" },
};

const ToastContainer = ({ toasts, onRemove }) => (
  <div className="pointer-events-none fixed z-[9999] flex flex-col gap-2
    bottom-[calc(16px+env(safe-area-inset-bottom,0px))]
    left-[calc(16px+env(safe-area-inset-left,0px))]
    right-[calc(16px+env(safe-area-inset-right,0px))]
    sm:bottom-auto sm:left-auto sm:top-[calc(16px+env(safe-area-inset-top,0px))] sm:w-[380px]">
    {toasts.map(({ id, type, message }) => {
      const { Icon, colors } = variants[type] || variants.info;
      return (
        <div
          key={id}
          className={`pointer-events-auto flex items-start gap-[10px] rounded-2xl border pl-[14px] pr-1
            text-[14px] leading-[20px] shadow-lg motion-safe:animate-[fadeSlideIn_180ms_ease-out]
            sm:rounded-xl ${colors}`}
        >
          <Icon size={20} className="mt-[14px] shrink-0" aria-hidden="true" />
          <div role={type === "error" ? "alert" : "status"}
            className="min-w-0 flex-1 py-[14px] [overflow-wrap:anywhere]">
            {message}
          </div>
          <button
            type="button"
            aria-label="Dismiss notification"
            onClick={() => onRemove(id)}
            className="mt-[2px] flex h-[44px] w-[44px] shrink-0 items-center justify-center rounded-full
              hover:bg-black/5 active:bg-black/10 focus-visible:outline focus-visible:outline-2 focus-visible:-outline-offset-4"
          >
            <X size={18} aria-hidden="true" />
          </button>
        </div>
      );
    })}
  </div>
);

export default ToastContainer;
