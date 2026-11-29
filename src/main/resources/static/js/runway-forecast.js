const runwayForecast = (() => {
    function calendarDay(date) {
        return Date.UTC(date.getFullYear(), date.getMonth(), date.getDate());
    }

    function depositEndDay(date) {
        const parts = typeof date === 'string' && /^\d{4}-\d{2}-\d{2}$/.test(date)
            ? date.split('-').map(Number)
            : date;
        return Array.isArray(parts) ? Date.UTC(parts[0], parts[1] - 1, parts[2]) : null;
    }

    function monthAnniversary(startDay, months) {
        const start = new Date(startDay);
        const year = start.getUTCFullYear();
        const month = start.getUTCMonth() + months;
        const lastDayOfMonth = new Date(Date.UTC(year, month + 1, 0)).getUTCDate();
        return Date.UTC(year, month, Math.min(start.getUTCDate(), lastDayOfMonth));
    }

    function buildPortfolio(accounts, today = new Date()) {
        const asOf = calendarDay(today);
        const deposits = [];
        let capital = 0;
        let annualIncome = 0;

        for (const account of accounts) {
            const amount = Number(account.amount);
            if (!Number.isFinite(amount) || amount <= 0) continue;
            capital += amount;

            if (account.type !== 'DEPOSIT' && account.type !== 'SAVINGS') continue;
            const rate = Number(account.depositInfo?.interestRate);
            if (!Number.isFinite(rate) || rate <= 0) continue;

            const endDay = account.type === 'DEPOSIT' ? depositEndDay(account.depositInfo.endDate) : null;
            if (endDay !== null && endDay <= asOf) continue;

            const income = amount * (rate / 100);
            annualIncome += income;
            deposits.push({ endDay, annualIncome: income });
        }

        const annualRatePct = capital > 0 ? annualIncome / capital * 100 : 0;
        return { capital, annualRatePct, deposits };
    }

    function monthlyPortfolioRate(portfolio, start, end) {
        if (portfolio.capital === 0) return 0;

        let annualIncome = 0;
        for (const deposit of portfolio.deposits) {
            const activeEnd = deposit.endDay === null ? end : Math.min(end, deposit.endDay);
            const activeFraction = Math.max(0, activeEnd - start) / (end - start);
            annualIncome += deposit.annualIncome * activeFraction;
        }
        return annualIncome / portfolio.capital / 12;
    }

    function parseInflationRate(value) {
        if (value == null || value === '') return null;
        const rate = Number(value);
        return Number.isFinite(rate) && rate > -100 ? rate : null;
    }

    function inflationByYear(inflation, currentYear) {
        const actual = parseInflationRate(inflation.actual?.annualRatePct);
        const target = parseInflationRate(inflation.targetRatePct);
        const forecast = Object.entries(inflation.forecast?.rates ?? {})
            .map(([year, rate]) => [Number(year), parseInflationRate(rate)])
            .filter(([year, rate]) => Number.isInteger(year) && rate !== null)
            .sort(([a], [b]) => a - b);
        const forecastByYear = new Map(forecast);
        const firstForecastYear = forecast[0]?.[0];
        const firstForecast = forecast[0]?.[1];
        const lastForecast = forecast.at(-1)?.[1];

        return (year) => {
            const observed = year === currentYear ? actual : null;
            const fallbackForecast = year < firstForecastYear ? firstForecast : lastForecast;
            const rate = observed ?? forecastByYear.get(year) ?? target ?? fallbackForecast ?? actual ?? 0;
            return rate / 100;
        };
    }

    function monthlyInflationFactor(start, end, inflationRate) {
        const year = new Date(start).getUTCFullYear();
        const nextYearStart = Date.UTC(year + 1, 0, 1);
        const currentYearFraction = (Math.min(end, nextYearStart) - start) / (end - start);
        const currentYearFactor = (1 + inflationRate(year)) ** (currentYearFraction / 12);
        if (currentYearFraction === 1) return currentYearFactor;

        return currentYearFactor * (1 + inflationRate(year + 1)) ** ((1 - currentYearFraction) / 12);
    }

    function* inflationMonths(inflation, today, monthsHorizon) {
        const firstDay = calendarDay(today);
        const inflationRate = inflationByYear(inflation, today.getFullYear());
        let startDay = firstDay;
        let realFactor = 1;
        for (let month = 1; month <= monthsHorizon; month++) {
            const endDay = monthAnniversary(firstDay, month);
            realFactor *= monthlyInflationFactor(startDay, endDay, inflationRate);
            yield { month, startDay, endDay, realFactor };
            startDay = endDay;
        }
    }

    function inflationFactors(inflation, today, monthsHorizon) {
        return [1, ...Array.from(inflationMonths(inflation, today, monthsHorizon), period => period.realFactor)];
    }

    function simulate({ capital, monthlySpend, monthlySalary = 0, portfolio, inflation, events = [],
        today = new Date(), monthsHorizon }) {
        const eventsByMonth = new Map();
        for (const event of events) {
            const currentTotal = eventsByMonth.get(event.month) ?? 0;
            eventsByMonth.set(event.month, currentTotal + event.amount);
        }

        let balance = capital;
        let spend = monthlySpend;
        let salary = monthlySalary;
        let depletionMonth = null;
        let monthlyYieldNow = 0;
        const series = [{ month: 0, nominal: balance, real: balance }];

        for (const { month, startDay, endDay, realFactor } of inflationMonths(inflation, today, monthsHorizon)) {
            const interest = balance * monthlyPortfolioRate(portfolio, startDay, endDay);
            if (month === 1) monthlyYieldNow = interest;
            balance += interest + salary - spend - (eventsByMonth.get(month) ?? 0);

            series.push({ month, nominal: Math.max(0, balance), real: Math.max(0, balance) / realFactor });
            if (balance < 0 || (balance === 0 && spend > salary)) {
                depletionMonth = month;
                break;
            }

            if (month % 12 === 0) {
                spend = monthlySpend * realFactor;
                salary = monthlySalary * realFactor;
            }
        }

        for (let month = series.length; month <= monthsHorizon; month++) {
            series.push({ month, nominal: 0, real: 0 });
        }
        return {
            series,
            depletionMonth,
            firstYearSpend: monthlySpend * 12,
            firstYearSalary: monthlySalary * 12,
            monthlyYieldNow
        };
    }

    return { buildPortfolio, simulate, inflationFactors };
})();
