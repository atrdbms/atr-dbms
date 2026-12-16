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

Give the link and access code only to ATR staff. To change the code, edit `setAccessCode` and run it.
