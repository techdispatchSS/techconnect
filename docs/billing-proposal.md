# Billing: what TechConnect would need

**A proposal for the project owner. Nothing here is built yet.**

TechConnect already records most of what a bill is made from. It lacks prices and the rules for applying them. This document lists what exists, what is missing, and a suggested order for building billing so that each step can be used on its own.

## What the system already records per job

| Billable input | Where it comes from | How reliable it is |
|---|---|---|
| Travel time | Accepted to arrived, from the status changes | Server timestamps; the technician cannot type it |
| Time on site | Arrived to work complete, less time on hold | Server timestamps; holds carry a reason the controller sees |
| Labour hours | Typed by the technician on the job report | Self-reported; can be compared with time on site |
| Travel distance | Where the technician accepted, to the site | A road route when a Google Routes key is set, otherwise a straight line (labelled as such) |
| Parts | Name, quantity and serial number on the job report | No prices, no stock codes |
| Proof of work | The customer's name, finger signature and date, plus at least 1 (up to 2) before and after photos | The server records the sign-off date; if the customer did not sign, the reason is stored |
| Client and site | The incident (from Freshdesk or entered by hand) | A client name only: no customer account or contract |
| Priority and SLA | The incident | Already used for SLA reporting |

## What is missing

1. **A customer (client) record.** Today a client is free text on the incident. Billing needs a customer entity with a billing contact, a VAT number, payment terms, and an accounting-system ID. Incidents would link to it, so the same customer is not billed under three spellings.
2. **Rate cards.** A default rate card, with an optional override per customer or contract. Each card holds:
   - a labour rate per hour, and the minimum billable time (for example 1 hour, then 15-minute increments);
   - a travel rate per km, a travel rate per hour, or both, with an optional free radius;
   - a call-out fee per job;
   - after-hours, weekend and public-holiday uplifts (for example ×1.5 or ×2), with the hours that count as "after hours";
   - an optional priority uplift (for example HIGH ×1.25).
3. **Prices on parts.** Either a small parts catalogue (code, description, cost, sell price) that technicians pick from, or a unit price the controller adds while reviewing the report. A catalogue gives cleaner data. Pricing at review is quicker to build.
4. **A billing line set per job.** This is a snapshot, worked out when the controller closes the job:
   - labour,
   - travel,
   - call-out,
   - any uplifts,
   - parts.

   Each line shows its quantity, rate and amount, and which rule produced it. Because it is a snapshot, later rate changes do not alter jobs that are already billed.
5. **Review before export.** The controller (or a finance role) can adjust a line, with a reason, before the job is marked ready to bill. For example, they can write off travel or apply goodwill. These adjustments go in the audit trail, the same as status changes.
6. **Public holidays.** A list per country, so holiday uplifts apply automatically. South Africa first.

## How the figures would be worked out

- **Labour** = time on site, rounded up to the card's billing increment, never below the minimum. The technician's typed hours are shown next to it. If the two differ by more than a set amount, the job is flagged for the reviewer instead of being chosen silently.
- **Travel** = distance × per-km rate and/or travel time × per-hour rate, after any free radius. A straight-line distance is marked as an estimate on the review screen.
- **Call-out** = flat fee per job.
- **After-hours and weekends** use the arrival time, in the site's time zone. A job that starts during working hours and runs past their end is split at the boundary.
- **Parts** = quantity × sell price.
- **Proof** = sign-off status. A job without a customer signature can still be billed, but it is flagged, and the export says so.

## Export

Invoices should be created in the accounting system, not in TechConnect. TechConnect should hand over clean, approved lines.

1. **First: a billing CSV** for a date range, with one row per billing line: customer, ticket, job, date, line type, quantity, rate, amount, sign-off status, and a link to the job. It extends the existing report CSV export and can be imported into Xero, QuickBooks or Sage.
2. **Later: direct push** to the accounting system's API (Xero or QuickBooks) as draft invoices per customer per period, once the CSV format has settled.
3. **Optional: a job sheet PDF** per job, with the report, parts, photos and signature, for customers who want proof attached to the invoice.

## Suggested order

| Step | What it gives | Size |
|---|---|---|
| 1 | Customer entity, with incidents linked to it | Medium |
| 2 | Default rate card, and billing lines worked out on close (labour, travel, call-out, parts at a price typed during review) | Medium |
| 3 | Billing CSV export, with sign-off status | Small |
| 4 | After-hours, weekend and public-holiday uplifts | Small–medium |
| 5 | Per-customer rate cards and a parts catalogue | Medium |
| 6 | Job sheet PDF; push to Xero or QuickBooks | Medium each |

Steps 1–3 already give a usable monthly billing run. Steps 4–6 make it more accurate and save manual work.

## Questions for the business

- Is labour billed on time on site (measured) or on the hours the technician types? The recommendation is measured time, with typed hours as a cross-check.
- Is travel billed per km, per hour, as a flat zone fee, or not at all for some customers?
- What are the after-hours hours, and do uplifts apply to travel as well as labour?
- Which accounting system is used, and who approves a billing run?
- Do any customers need the job sheet (photos and signature) attached to every invoice?
