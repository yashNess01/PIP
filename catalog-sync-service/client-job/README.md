# Client job

A small script that runs outside the application. Each client has one settings file and one schedule.
Changing a time, a folder or a client needs no restart of the application.

## What it does

1. Checks if the application is up. If not, it checks again every 5 minutes (`CHECK_MINUTES`), for up to 60 minutes (`WAIT_MINUTES`).
2. Sends the data:
   - `MODE=UPLOAD`: sends every `.csv` file of the client's folder to the upload API.
   - `MODE=TRIGGER`: tells the service to read the partner's own source (partner API, S3 or shared folder).
3. Prints the answer of the API and the next run time. The service answers 202 at once and works in the background.
4. Moves each file to `done/` or `failed/` and writes a log to `logs/<client>.log`.

The run is saved with `trigger_type = SCHEDULED`, so you can tell it from a manual start (`MANUAL`) and an upload by hand (`UPLOAD`).

The service checks the data, loads it and sends the summary email, the same as for a normal upload.

## Set up a client

1. Copy the folder `client-job` to the computer that runs the job. It needs `bash` and `curl` (on Windows: Git Bash).
2. Copy `clients/upload.conf.example` to `clients/zudio.conf` and fill in the values. `KEY=value`, no spaces, no quotes.
3. Try it once by hand: `bash run-client-job.sh zudio now`

Keep the `.conf` file private: it holds the API key. Git ignores it.

| Mode | Role of the key | Who can run it |
|---|---|---|
| `UPLOAD` | PARTNER (only its own data) | the client or your team |
| `TRIGGER` | OPERATOR (works for **all** partners) | only your own team |

## Set the time and start it

The time is one line in the settings file, in cron format with 6 parts: `second minute hour day month weekday`. The second is always 0.

| You want | Line |
|---|---|
| Every day at 02:00 | `SCHEDULE=0 0 2 * * *` |
| Every day at 23:30 | `SCHEDULE=0 30 23 * * *` |
| Every 2 minutes | `SCHEDULE=0 */2 * * * *` |
| Every 2 hours | `SCHEDULE=0 0 */2 * * *` |
| Monday to Friday at 02:00 | `SCHEDULE=0 0 2 * * MON-FRI` |
| At 08:00 and 20:00 | `SCHEDULE=0 0 8,20 * * *` |

Without this line the job runs at 02:00. When there are no new files, nothing is sent.

Use once a day for a partner API such as FRESHMART: an API has no "new file", so every run reads everything again, adds a run to the history and can send an email.

Then start the script once:

```
bash run-client-job.sh zudio
```

It keeps running and shows the next run time. Change the line in the file at any time: the script sees it within about 20 seconds. Nothing is restarted.

| Command | What it does |
|---|---|
| `bash run-client-job.sh zudio` | Keeps running, works at the set times |
| `nohup bash run-client-job.sh zudio >/dev/null 2>&1 &` | The same, in the background |
| `bash start-all.sh` | Starts all clients in the background. Clients without a key are left out |
| `bash start-all.sh stop` | Stops all clients |
| `tail -F logs/zudio.log` | Shows the log |
| `bash run-client-job.sh zudio now` | Does the job once, now, and ends |
| `bash run-client-job.sh zudio stop` | Stops the running script |

The script ends when the computer restarts or the user signs out. Start it again after that. If the computer sleeps at that time, the job starts when it wakes up.

**Log size:** when `zudio.log` reaches 5 MB it becomes `zudio.log.1` and a new file starts. Older files move to `.2` and `.3`, and the oldest is deleted, so a client uses about 20 MB at most.

**On a server**, let the system start the job instead, because it also survives a restart. Use the word `now`; The time in the settings file is then not used.

- Linux, `crontab -e`: `0 2 * * * bash /opt/client-job/run-client-job.sh zudio now`
- Windows Task Scheduler, daily task. Program: `C:\Program Files\Git\bin\bash.exe`, arguments: `C:/client-job/run-client-job.sh zudio now`

Use one way for each client, not both.

## Answers of the API

| Answer | What the script does |
|---|---|
| 202 | Received: file goes to `done/`, the result comes by email. Wrong rows are also in that email |
| 200 | Accepted: file goes to `done/` |
| 409 duplicate | File goes to `done/`, it was loaded before |
| 400, 422 | File goes to `failed/`, with the answer next to it. Correct the file and put it back |
| 409 busy, 429, 502 to 504, no answer | Tries 5 times, then the files stay for the next run |
| 500 | File stays for the next run. When the job runs more than once a day, it goes to `failed/`, so it is not sent again and again |
| 401, 403, 404 | Stops. Check `API_KEY` and `PARTNER` |

`done/` means "sent to the service", not "every row was loaded".

Exit code of `now`: 0 = all done, 1 = something needs attention (see the log), 2 = wrong settings.

## The built-in nightly job

It is off by default, so nothing is loaded twice. To use it again, start the application with
`NIGHTLY_CRON="0 0 2 * * *"` and remove the client jobs with `MODE=TRIGGER`.
