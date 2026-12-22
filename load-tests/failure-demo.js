import http from 'k6/http';
import { Counter, Trend } from 'k6/metrics';

const okCount = new Counter('resp_ok');
const fallbackCount = new Counter('resp_fallback');
const otherCount = new Counter('resp_other');
const okLatency = new Trend('latency_ok', true);
const fallbackLatency = new Trend('latency_fallback', true);

export const options = {
    scenarios: {
        steady: {
            executor: 'constant-arrival-rate',
            rate: 40,
            timeUnit: '1s',
            duration: '150s',
            preAllocatedVUs: 50,
            maxVUs: 200,
        },
    },
    summaryTrendStats: ['avg', 'med', 'p(90)', 'p(95)', 'p(99)', 'max'],
};

export default function () {
    const res = http.get(__ENV.TARGET || 'http://localhost:8080/lt/hello');
    if (res.status === 200) {
        okCount.add(1);
        okLatency.add(res.timings.duration);
    } else if (res.status === 503 && res.headers['X-Fallback'] === 'true') {
        fallbackCount.add(1);
        fallbackLatency.add(res.timings.duration);
    } else {
        otherCount.add(1);
    }
}