---
name: "Saint Deni Frota — Sage & Espresso"
description: "Daylight logistics command center design system for Saint Deni • Rota em Mãos fleet tracking and driver reporting."
---

## Overview

A calm, high-legibility daytime command center built for fleet managers overseeing bakery and pasta distribution across Mauá and Ribeirão Pires. The interface pairs a soft sage-tinted canvas with deep pine primary actions and warm roasted copper accents, keeping live GPS maps, stop timelines, and container balances (`caixa`, `tela25`, `tela30`) immediately scannable without visual fatigue.

## Colors

The palette uses **Deep Pine** (`#003629` / `#1B4D3E`) for primary navigation and active dispatch controls, **Roasted Copper** (`#954A08`) for route highlights and container alerts, and **Soft Sage** (`#F8FAF8` / `#F2F4F2`) surfaces for effortless daytime readability. Status tokens (`success`, `warning`, `error`) are reserved strictly for delivery states, GPS connectivity, and payment reconciliation.

```yaml
colors:
  success: "#1F6E58"
  on-success: "#FFFFFF"
  success-container: "#D3EFE4"
  on-success-container: "#0B3B2D"
  warning: "#A65A00"
  on-warning: "#FFFFFF"
  warning-container: "#FFE8CC"
  on-warning-container: "#522A00"
  light:
    primary: "#003629"
    on-primary: "#FFFFFF"
    primary-container: "#1B4D3E"
    on-primary-container: "#BAEED9"
    secondary: "#954A08"
    on-secondary: "#FFFFFF"
    secondary-container: "#FFDCC7"
    on-secondary-container: "#512400"
    tertiary: "#4C221C"
    on-tertiary: "#FFFFFF"
    tertiary-container: "#FFDAD5"
    on-tertiary-container: "#4E241E"
    error: "#BA1A1A"
    on-error: "#FFFFFF"
    error-container: "#FFDAD6"
    on-error-container: "#93000A"
    background: "#F8FAF8"
    on-background: "#191C1B"
    surface: "#F8FAF8"
    surface-dim: "#D8DAD9"
    surface-bright: "#FFFFFF"
    surface-container-lowest: "#FFFFFF"
    surface-container-low: "#F2F4F2"
    surface-container: "#ECEEEC"
    surface-container-high: "#E6E9E7"
    surface-container-highest: "#E1E3E1"
    on-surface: "#191C1B"
    surface-variant: "#DCE5DF"
    on-surface-variant: "#404945"
    outline: "#707974"
    outline-variant: "#C0C9C3"
    inverse-surface: "#2E3130"
    inverse-on-surface: "#EFF1EF"
    inverse-primary: "#9ED1BD"
  dark:
    primary: "#9ED1BD"
    on-primary: "#00382A"
    primary-container: "#1B4D3E"
    on-primary-container: "#BAEED9"
    secondary: "#FFB787"
    on-secondary: "#512400"
    secondary-container: "#8B4300"
    on-secondary-container: "#FFDCC7"
    tertiary: "#FAB6AC"
    on-tertiary: "#4E241E"
    tertiary-container: "#673831"
    on-tertiary-container: "#FFDAD5"
    error: "#FFB4AB"
    on-error: "#690005"
    error-container: "#93000A"
    on-error-container: "#FFDAD6"
    background: "#111413"
    on-background: "#E1E3E1"
    surface: "#111413"
    surface-dim: "#111413"
    surface-bright: "#363A39"
    surface-container-lowest: "#0B0F0E"
    surface-container-low: "#191C1B"
    surface-container: "#1D201F"
    surface-container-high: "#272B2A"
    surface-container-highest: "#323534"
    on-surface: "#E1E3E1"
    surface-variant: "#404945"
    on-surface-variant: "#C0C9C3"
    outline: "#8A938E"
    outline-variant: "#404945"
    inverse-surface: "#E1E3E1"
    inverse-on-surface: "#2E3130"
    inverse-primary: "#376757"
```

## Typography

**Outfit** anchors display numbers, page titles, and section headings with geometric clarity. **Hanken Grotesk** handles all operational tables, stop addresses, and delivery notes. **Source Code Pro** formats GPS coordinates, trip timestamps, pairing codes, and container counts with `tabular-nums`.

```yaml
typography:
  display-lg:
    fontFamily: "Outfit"
    fontSize: 36px
    fontWeight: 700
    lineHeight: 44px
    letterSpacing: -0.5px
  display-lg-mobile:
    fontFamily: "Outfit"
    fontSize: 28px
    fontWeight: 700
    lineHeight: 34px
    letterSpacing: -0.25px
  headline-lg:
    fontFamily: "Outfit"
    fontSize: 24px
    fontWeight: 600
    lineHeight: 32px
    letterSpacing: -0.25px
  headline-md:
    fontFamily: "Outfit"
    fontSize: 20px
    fontWeight: 600
    lineHeight: 28px
    letterSpacing: -0.15px
  title-lg:
    fontFamily: "Outfit"
    fontSize: 18px
    fontWeight: 600
    lineHeight: 24px
    letterSpacing: 0px
  title-md:
    fontFamily: "Hanken Grotesk"
    fontSize: 16px
    fontWeight: 600
    lineHeight: 22px
    letterSpacing: 0px
  body-lg:
    fontFamily: "Hanken Grotesk"
    fontSize: 15px
    fontWeight: 400
    lineHeight: 22px
    letterSpacing: 0px
  body-md:
    fontFamily: "Hanken Grotesk"
    fontSize: 14px
    fontWeight: 400
    lineHeight: 20px
    letterSpacing: 0px
  body-sm:
    fontFamily: "Hanken Grotesk"
    fontSize: 12px
    fontWeight: 400
    lineHeight: 16px
    letterSpacing: 0.1px
  label-lg:
    fontFamily: "Hanken Grotesk"
    fontSize: 14px
    fontWeight: 600
    lineHeight: 20px
    letterSpacing: 0.1px
  label-md:
    fontFamily: "Hanken Grotesk"
    fontSize: 12px
    fontWeight: 600
    lineHeight: 16px
    letterSpacing: 0.2px
  label-sm:
    fontFamily: "Hanken Grotesk"
    fontSize: 11px
    fontWeight: 600
    lineHeight: 14px
    letterSpacing: 0.3px
  mono-md:
    fontFamily: "Source Code Pro"
    fontSize: 13px
    fontWeight: 500
    lineHeight: 18px
    letterSpacing: 0px
  mono-sm:
    fontFamily: "Source Code Pro"
    fontSize: 11px
    fontWeight: 500
    lineHeight: 16px
    letterSpacing: 0px
```

## Layout & Spacing

Desktop web layout (`1280px+`) uses a persistent left navigation rail (`240px`) paired with a fluid main workspace (`padding: 24px`, `gap: 20px`) built on a 12-column CSS Grid. On the live tracking view, the workspace splits 62% interactive route map to 38% active driver & stop timeline inspector.

```yaml
spacing:
  gutter-xs: 4px
  gutter-sm: 8px
  gutter-md: 12px
  gutter-lg: 16px
  gutter-xl: 24px
  section: 32px
  page-margin: 24px
```

## Elevation & Depth

Hierarchy relies on tonal surface layering (`surface` -> `surface-container-low` -> `surface-container-lowest`) with subtle `1px` `outline-variant` hairlines and soft, low-opacity ambient elevation on floating map controls and modals. Never use heavy drop shadows or backdrop blur.

## Shapes

Pill-forward operational geometry: `16px` (`rounded-lg`) for primary cards, map containers, and report panels; `12px` (`rounded-md`) for nested list items and table wrappers; and `9999px` (`rounded-full`) for all action buttons, status chips, and filter pills.

```yaml
rounded:
  sm: 6px
  DEFAULT: 12px
  md: 12px
  lg: 16px
  xl: 24px
  full: 9999px
```

## Motion & Micro-interaction

Motion is crisp and functional. Interactive state changes (tab switches, driver selection, stop inspection) resolve in `120ms`, while drawers and pairing modals enter smoothly in `220ms` with deceleration easing. Only `transform`, `opacity`, and color properties animate.

```yaml
motion:
  state-change:
    duration: 120ms
    delay: 0ms
    timingFunction: ease-out
  surface-enter:
    duration: 220ms
    delay: 0ms
    timingFunction: cubic-bezier(0.2, 0, 0, 1)
  surface-exit:
    duration: 150ms
    delay: 0ms
    timingFunction: cubic-bezier(0.3, 0, 1, 1)
```

## Voice & Content Strategy

- **Tone:** Direct, operational, and clear in Brazilian Portuguese (`PT-BR`). Avoid marketing fluff.
- **Capitalization:** Sentence case for headings, buttons, and table headers (`Painel ao vivo`, `Conectar motorista`, `Exportar relatório`).
- **Terminology:** Use `Viagem` for trips, `Parada` for stops, `Motorista` for drivers, `Caixas` / `Telas 25` / `Telas 30` for containers, and `PIX` / `Dinheiro` / `Boleto` for payment methods.
- **Numbers & Timestamps:** Always apply `tabular-nums` for times (`13:20`), coordinates (`-23.6747, -46.4470`), currency (`R$ 307,25`), and container counts.

## Components

Component implementations live as individual HTML sticker sheet files in
`components/`. Each file contains the canonical, styled HTML components with
`<!-- COMPONENT: name -->` comment markers. Read each file before use.

- **Badge** → `@components/badge.html` — `badge-numeric`, `badge-dot`
- **Button** → `@components/button.html` — `button-primary`, `button-icon`, `button-with-icon`
- **Card** → `@components/card.html` — `card-elevated`, `card-action`, `card-interactive`, `card-interactive-2`
- **Table** → `@components/table.html` — `table-standard`, `table-interactive`, `table-selectable`
- **Tabs** → `@components/tabs.html` — `tabs-horizontal`, `tabs-with-icon`
