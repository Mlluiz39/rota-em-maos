(function () {
  "use strict";

  let pending = null;
  let lastFocus = null;

  const overlay = document.createElement("div");
  overlay.className = "confirm-overlay";
  overlay.hidden = true;
  overlay.innerHTML =
    '<div class="confirm-card" role="dialog" aria-modal="true" aria-labelledby="confirm-title" aria-describedby="confirm-message">' +
      '<div class="confirm-icon" aria-hidden="true">!</div>' +
      '<h2 id="confirm-title">Confirmar ação</h2>' +
      '<p id="confirm-message"></p>' +
      '<div class="confirm-actions">' +
        '<button type="button" class="ghost" data-confirm-cancel>Cancelar</button>' +
        '<button type="button" class="confirm-danger" data-confirm-ok>Confirmar</button>' +
      '</div>' +
    '</div>';

  function close() {
    overlay.hidden = true;
    pending = null;
    document.body.classList.remove("confirm-open");
    if (lastFocus && typeof lastFocus.focus === "function") lastFocus.focus();
  }

  function open(form) {
    pending = form;
    lastFocus = document.activeElement;
    const title = form.getAttribute("data-confirm-title");
    if (title) overlay.querySelector("#confirm-title").textContent = title;
    overlay.querySelector("#confirm-message").textContent = form.getAttribute("data-confirm") || "Deseja continuar?";
    overlay.hidden = false;
    document.body.classList.add("confirm-open");
    overlay.querySelector("[data-confirm-cancel]").focus();
  }

  function confirm() {
    const form = pending;
    if (!form) return;
    close();
    form.dataset.confirmed = "1";
    if (typeof form.requestSubmit === "function") form.requestSubmit();
    else form.submit();
    setTimeout(function () { delete form.dataset.confirmed; }, 0);
  }

  document.addEventListener("submit", function (event) {
    const form = event.target;
    if (!(form instanceof HTMLFormElement) || !form.hasAttribute("data-confirm")) return;
    if (form.dataset.confirmed === "1") {
      delete form.dataset.confirmed;
      return;
    }
    event.preventDefault();
    open(form);
  });

  document.body.appendChild(overlay);
  overlay.querySelector("[data-confirm-cancel]").addEventListener("click", close);
  overlay.querySelector("[data-confirm-ok]").addEventListener("click", confirm);
  overlay.addEventListener("click", function (event) {
    if (event.target === overlay) close();
  });
  document.addEventListener("keydown", function (event) {
    if (overlay.hidden) return;
    if (event.key === "Escape") {
      event.preventDefault();
      close();
    }
    if (event.key === "Tab") {
      const focusable = overlay.querySelectorAll("button");
      const first = focusable[0];
      const last = focusable[focusable.length - 1];
      if (event.shiftKey && document.activeElement === first) {
        event.preventDefault();
        last.focus();
      } else if (!event.shiftKey && document.activeElement === last) {
        event.preventDefault();
        first.focus();
      }
    }
  });
})();
