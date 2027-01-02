# Comic period companion v1
Signed, UID-checked caller and existing opt-in only. New comic-period.v1
method takes exactly WEEK, MONTH, YEAR or ALL. Response is bounded totals
and day/month/year bucket labels and counts. No individual dates beyond
bucket labels, event identifiers, titles, series, character names, server
information or credentials. Existing comic-summary.v1 stays unchanged.
BookGoblin loads explicitly and clears on background/period changes.
Existing Reader versions fall back to clearly labelled all-time totals;
the selected book period is never implied for legacy comic totals.
Current device time zone and session end determine dates. Book logs,
listening minutes and observed comic pages are distinct measures.
No new consent scope beyond aggregate counts; no new permissions/network.
Run statistics and real signed paired-app tests remain outstanding.
