# Saving script for the Beat Information Book sheet

The book app saves every entry to the Google Sheet
"Beat Information Book - Amrabad Tiger Reserve (records)", one tab per register.
This script, attached to that sheet, receives the entries from the GitHub copy of the app.
It writes only to that sheet. The area statement, water grid, RoFR, M-STrIPES and other module sheets are never opened.

Setup, once:
1. Open the sheet, then Extensions > Apps Script. Replace the code with `Code.gs` from this folder and save.
2. Choose `setup` in the function list and press Run. Allow access. The access code is shown in the Execution log.
3. Deploy > New deployment > Select type: Web app. Execute as: Me. Who has access: Anyone. Deploy and copy the link ending in /exec.
4. In the book app open "Beats, backup & import" > "Shared Google Sheet", paste the link and the access code, and press Connect.

The closed sheets in `SOURCES` (DFO findings, tiger records, field staff books) are read with the person's ATR-DBMS login, no access code.
For that, run `checkLoginService` once and allow the permission. The access code is still needed to open a whole book saved in the sheet.

Give the link and access code only to ATR staff. To change the code, edit `setAccessCode` and run it.

# Forest cover change points from the TGFMIS portal (`fcc-points.gs`)

A separate, stand-alone script (not attached to any sheet). Every 6 hours it reads the department's two public reports, FSI and GEE,
for the circle Amarabad TR, and gives the points to the book as a web app. It opens no Google file.

Setup, once, in the account of the modules: new Apps Script project, paste `fcc-points.gs`, run `setup`, run `refresh` once more if the log
says periods were not read yet, then Deploy > Web app (Execute as: Me, access: Anyone). Its /exec link is `FCCAPI` in `bib/index.html`; after a change deploy a new version of the SAME deployment.
`bib/fcc-tgfmis.json` is a saved copy of its answer, used when the script does not answer.

# Offence cases from the TGFMIS portal (`por-cases.gs`)

Second file of the same stand-alone project as `fcc-points.gs`. Every 6 hours it reads the department's public offence register for the
circle Amarabad TR; the web app gives the cases at `<link>?what=por`, and the book puts them in "Offence cases register (POR)".
The report names no accused person.

Setup, once: paste both files into the project, run `setupPor`, then deploy a new version of the SAME deployment.
`bib/por-tgfmis.json` is a saved copy of its answer, used when the script does not answer.
