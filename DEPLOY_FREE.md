# Put Krikbuzz online for free

This uses two free accounts: **Neon** for the database and **Render** for the website. `render.yaml` describes
everything Render has to create, so you only fill in a form.

## Steps

1. **Database.** Sign up at <https://neon.com>, create a project named `krikbuzz` and pick the Singapore region.
   Press **Connect** and copy the connection string. It starts with `postgresql://`. Keep it private.
2. **Website.** Sign up at <https://render.com> with GitHub. Open <https://dashboard.render.com/blueprints>, press
   **New Blueprint Instance**, choose `krikbuzz-live` and the branch `develop`.
3. **Fill in the values Render asks for.** Type them only into Render, never into a file or a chat.

   | Name | What to enter |
   |---|---|
   | `DATABASE_URL` | The Neon connection string |
   | `ADMIN_EMAIL` | Your email, used to log in as admin |
   | `ADMIN_USERNAME` | Letters, digits and underscore only |
   | `ADMIN_PASSWORD` | A new password, 8 to 72 characters |
   | `CRICKETDATA_API_KEY` | The value from your own `.env` |
   | `GEMINI_API_KEY` | The value from your own `.env` |

4. Press **Deploy Blueprint**. The first build can take 10 minutes or more. When `krikbuzz` shows **Live**, open the
   `onrender.com` address on its page and log in with your admin account.
5. After that first login works, delete `ADMIN_PASSWORD` in Render under `krikbuzz`, **Environment**. The account stays.

The online site starts with an empty database. Accounts, chats and matches on your computer are not copied.

## Only one copy may fetch scores

The CricketData key allows 100 requests a day for all copies together, and each copy counts only its own. Once the
site is online, set `CRICKETDATA_POLLING_ENABLED=false` in the `.env` on your computer and restart Docker there.

## Limits of the free plans (checked 26 December 2026)

- Render stops the site after 15 minutes without visitors. The next visitor waits while it starts, about 2 to 3
  minutes in a test at the free plan's size. Scores are not fetched while it is stopped, so open the site a few
  minutes before a match and keep it open.
- Render gives 750 running hours a month, shared by `krikbuzz` and `krikbuzz-ml`. Neon gives about 400 hours a month at
  its smallest size and 1 GB of storage. Do not use an "uptime" service to keep the site awake all day: it would use up
  these hours and the site would stop until the next month.
- `krikbuzz-ml` sleeps separately, so win probability can be missing for the first minutes.
- The paid way to avoid sleeping starts at $7 a month for `krikbuzz` on Render. Always-on use also needs more than
  Neon's free hours.

## Updating the site

Push to `develop`. Render publishes the new version after the GitHub checks pass.
