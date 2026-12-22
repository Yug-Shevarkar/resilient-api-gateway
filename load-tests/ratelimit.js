import http from 'k6/http';
import { Counter } from 'k6/metrics';

const allowed = new Counter('rl_allowed');
const limited = new Counter('rl_limited');
const unexpected = new Counter('rl_unexpected');

export const options = {
    scenarios: {
        overload: {
            executor: 'constant-arrival-rate',
            rate: 200,
            timeUnit: '1s',
            duration: '20s',
            preAllocatedVUs: 50,
            maxVUs: 200,
        },
    },
};

export default function () {
    const res = http.get(__ENV.TARGET || 'http://localhost:8080/ltl/hello');
    if (res.status === 200) allowed.add(1);
    else if (res.status === 429) limited.add(1);
    else unexpected.add(1);
}