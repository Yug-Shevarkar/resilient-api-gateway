import http from 'k6/http';
import { check } from 'k6';

const TARGET = __ENV.TARGET;
const API_KEY = __ENV.API_KEY;

export const options = {
    scenarios: {
        steady: {
            executor: 'constant-vus',
            vus: Number(__ENV.VUS || 50),
            duration: __ENV.DURATION || '30s',
        },
    },
    summaryTrendStats: ['avg', 'med', 'p(90)', 'p(95)', 'p(99)', 'max'],
};

export default function () {
    const params = API_KEY ? { headers: { 'X-API-Key': API_KEY } } : {};
    const res = http.get(TARGET, params);
    check(res, { 'status is 200': (r) => r.status === 200 });
}