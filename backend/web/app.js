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

(function () {
  "use strict";

  const picker = document.querySelector("[data-day-picker]");
  if (!picker) return;
  const native = picker.querySelector(".day-picker-native");
  const toggle = picker.querySelector(".day-picker-toggle");
  const valueEl = picker.querySelector(".day-picker-value");
  const popover = picker.querySelector(".day-picker-popover");
  if (!native || !toggle || !valueEl || !popover) return;

  const today = startOfDay(new Date());
  let selected = parseISO(native.value) || today;
  if (!parseISO(native.value)) native.value = toISO(selected);
  let view = new Date(selected.getFullYear(), selected.getMonth(), 1);
  let open = false;

  function pad(value) { return String(value).padStart(2, "0"); }
  function toISO(date) {
    return date.getFullYear() + "-" + pad(date.getMonth() + 1) + "-" + pad(date.getDate());
  }
  function parseISO(value) {
    const match = /^(\d{4})-(\d{2})-(\d{2})$/.exec(String(value || ""));
    if (!match) return null;
    const date = new Date(Number(match[1]), Number(match[2]) - 1, Number(match[3]));
    if (date.getFullYear() !== Number(match[1]) || date.getMonth() !== Number(match[2]) - 1 || date.getDate() !== Number(match[3])) return null;
    return date;
  }
  function startOfDay(date) {
    return new Date(date.getFullYear(), date.getMonth(), date.getDate());
  }
  function sameDay(a, b) {
    return !!a && !!b && a.getFullYear() === b.getFullYear() && a.getMonth() === b.getMonth() && a.getDate() === b.getDate();
  }
  function capitalize(text) {
    return text.charAt(0).toUpperCase() + text.slice(1);
  }
  function formatValue(date) {
    const formatted = date.toLocaleDateString("pt-BR", { day: "2-digit", month: "2-digit", year: "numeric" });
    if (sameDay(date, today)) return "Hoje · " + formatted;
    const weekday = date.toLocaleDateString("pt-BR", { weekday: "short" }).replace(".", "");
    return capitalize(weekday) + " · " + formatted;
  }
  function updateValue() {
    valueEl.textContent = formatValue(selected);
  }
  function button(text, label, className) {
    const node = document.createElement("button");
    node.type = "button";
    node.textContent = text;
    if (label) node.setAttribute("aria-label", label);
    if (className) node.className = className;
    return node;
  }
  function focusDay() {
    const target = popover.querySelector(".day-picker-day.is-selected") || popover.querySelector(".day-picker-day.is-today") || popover.querySelector(".day-picker-day");
    if (target) target.focus();
  }
  function focusNav(direction) {
    const target = popover.querySelector('[data-nav="' + direction + '"]');
    if (target) target.focus();
  }
  function close(restoreFocus) {
    if (!open) return;
    open = false;
    popover.hidden = true;
    toggle.setAttribute("aria-expanded", "false");
    if (restoreFocus) toggle.focus();
  }
  function choose(date) {
    selected = startOfDay(date);
    view = new Date(selected.getFullYear(), selected.getMonth(), 1);
    native.value = toISO(selected);
    updateValue();
    native.dispatchEvent(new Event("change", { bubbles: true }));
    close(true);
  }
  function renderCalendar() {
    popover.innerHTML = "";
    const head = document.createElement("div");
    head.className = "day-picker-head";
    const prev = button("‹", "Mês anterior", "day-picker-nav");
    const next = button("›", "Próximo mês", "day-picker-nav");
    prev.dataset.nav = "prev";
    next.dataset.nav = "next";
    const title = document.createElement("strong");
    title.textContent = capitalize(view.toLocaleDateString("pt-BR", { month: "long", year: "numeric" }));
    prev.addEventListener("click", function () {
      view = new Date(view.getFullYear(), view.getMonth() - 1, 1);
      renderCalendar();
      focusNav("prev");
    });
    next.addEventListener("click", function () {
      view = new Date(view.getFullYear(), view.getMonth() + 1, 1);
      renderCalendar();
      focusNav("next");
    });
    head.append(prev, title, next);
    popover.append(head);

    const week = document.createElement("div");
    week.className = "day-picker-week";
    week.setAttribute("aria-hidden", "true");
    ["Dom", "Seg", "Ter", "Qua", "Qui", "Sex", "Sáb"].forEach(function (name) {
      const item = document.createElement("span");
      item.textContent = name;
      week.append(item);
    });
    popover.append(week);

    const grid = document.createElement("div");
    grid.className = "day-picker-grid";
    grid.setAttribute("role", "grid");
    const firstWeekday = new Date(view.getFullYear(), view.getMonth(), 1).getDay();
    const daysInMonth = new Date(view.getFullYear(), view.getMonth() + 1, 0).getDate();
    function blank() {
      const span = document.createElement("span");
      span.className = "day-picker-empty";
      span.setAttribute("aria-hidden", "true");
      grid.append(span);
    }
    for (let i = 0; i < firstWeekday; i++) blank();
    for (let day = 1; day <= daysInMonth; day++) {
      const date = new Date(view.getFullYear(), view.getMonth(), day);
      const isSelected = sameDay(date, selected);
      const node = button(String(day), date.toLocaleDateString("pt-BR", { weekday: "long", day: "numeric", month: "long", year: "numeric" }), "day-picker-day");
      node.setAttribute("role", "gridcell");
      node.setAttribute("aria-selected", isSelected ? "true" : "false");
      node.classList.toggle("is-selected", isSelected);
      node.classList.toggle("is-today", sameDay(date, today));
      node.dataset.date = toISO(date);
      node.addEventListener("click", function () { choose(date); });
      grid.append(node);
    }
    while (grid.children.length % 7 !== 0) blank();
    if (grid.children.length < 42) {
      while (grid.children.length < 42) blank();
    }
    popover.append(grid);

    const foot = document.createElement("div");
    foot.className = "day-picker-foot";
    const todayButton = button("Hoje", "", "");
    todayButton.addEventListener("click", function () {
      const now = startOfDay(new Date());
      selected = now;
      view = new Date(now.getFullYear(), now.getMonth(), 1);
      native.value = toISO(now);
      updateValue();
      native.dispatchEvent(new Event("change", { bubbles: true }));
      close(true);
    });
    const closeButton = button("Fechar", "", "");
    closeButton.addEventListener("click", function () { close(true); });
    foot.append(todayButton, closeButton);
    popover.append(foot);
  }
  function openCalendar() {
    view = new Date(selected.getFullYear(), selected.getMonth(), 1);
    renderCalendar();
    popover.hidden = false;
    open = true;
    toggle.setAttribute("aria-expanded", "true");
    focusDay();
  }
  toggle.addEventListener("click", function () {
    if (open) close(false);
    else openCalendar();
  });
  document.addEventListener("click", function (event) {
    if (open && !picker.contains(event.target)) close(false);
  });
  document.addEventListener("keydown", function (event) {
    if (!open || event.key !== "Escape") return;
    event.preventDefault();
    close(true);
  });
  popover.addEventListener("keydown", function (event) {
    if (!["ArrowLeft", "ArrowRight", "ArrowUp", "ArrowDown"].includes(event.key)) return;
    const active = document.activeElement;
    if (!active || !active.classList.contains("day-picker-day")) return;
    event.preventDefault();
    const base = parseISO(active.dataset.date);
    if (!base) return;
    const delta = event.key === "ArrowLeft" ? -1 : event.key === "ArrowRight" ? 1 : event.key === "ArrowUp" ? -7 : 7;
    const target = new Date(base.getFullYear(), base.getMonth(), base.getDate() + delta);
    if (target.getMonth() !== view.getMonth() || target.getFullYear() !== view.getFullYear()) {
      view = new Date(target.getFullYear(), target.getMonth(), 1);
      renderCalendar();
    }
    const next = Array.from(popover.querySelectorAll(".day-picker-day")).find(function (node) {
      return node.dataset.date === toISO(target);
    });
    if (next) next.focus();
  });

  picker.classList.add("is-enhanced");
  updateValue();
})();
