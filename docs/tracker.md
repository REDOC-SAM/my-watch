# Connecting your own spend tracker

Optional. Put its address and a long random key in `Settings.java`. Both requests carry `Authorization: Bearer <key>`; answer 401 to anything else.

**`POST <address>`** receives what is new since last time:

```json
{
  "payments": [{"ref": "600000000001", "amount": 260.0, "payee": "Sample Shop", "date": "2026-12-24", "time": "11:25", "bank": "icici"}],
  "days": [{"date": "2026-12-24", "steps": 6400, "rideSteps": 0, "walkMin": 35, "night": {"from": "23:10", "to": "06:40", "asleepMin": 430}, "naps": [], "workouts": [], "gym": []}],
  "today": true, "review": true
}
```

A payment may arrive twice: `bank` and `ref` together are its identity. An amount below zero is money received. When `today` or `review` is
asked for, answer with:

```json
{
  "today": {"date": "2026-12-24", "left": 640, "budget": 900},
  "review": {"at": 1798300000000, "headline": "A steady week", "points": ["Slept 7 h on average"], "next": "Same again"}
}
```

**`GET <address>/spending?days=56`** answers with totals per day for the Trends page; `usual` is day-to-day spending only, and `unsorted` is how
many payments still wait to be sorted:

```json
{"spending": {"from": "2026-10-30", "to": "2026-12-24", "days": [{"date": "2026-10-30", "all": 850, "usual": 420}], "unsorted": 1}}
```
