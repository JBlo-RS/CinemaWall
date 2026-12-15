# Cinema Wall AI Remote (for Vercel)

An upgraded Phone Remote and AI Concierge server for **Cinema Wall**, powered by the Google Gemini API.

## What it does
- **Ask in plain English (or by voice)** from your phone: *"Put the football on in HD"*, *"Gritty 90s heist film under 2 hours"*, or *"What's good on live TV right now?"*.
- **Checks what your TV actually has** over Cinema Wall's existing `ntfy.sh` Phone Remote link—zero extra IPTV logins needed.
- **One tap to play** straight on your Firestick.
- **Also powers the "Ask AI" screen inside Cinema Wall** on your TV, so one Gemini API key in Vercel runs both your phone and all your TVs/tablets.

## Deploy to Vercel (3 quick steps)
1. Get a free Google Gemini API key from [Google AI Studio](https://aistudio.google.com/apikey).
2. In Vercel, import your `JBlo-RS/CinemaWall` repo (or deploy this `vercel-remote` folder directly) and set the **Root Directory** to `vercel-remote`.
3. In Vercel **Project Settings › Environment Variables**, add:
   - `GEMINI_API_KEY` = your Google Gemini API key
   - *(Optional)* `GEMINI_MODEL` = `gemini-3.5-flash-lite` (this is the default)

## Test locally
Create a file called `.env.local` in this folder containing:
```
GEMINI_API_KEY=your_key_here
```
Then run:
```
npm run dev
```
Open `http://localhost:3000` in your browser.
