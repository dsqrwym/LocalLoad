if (process.env.LOCALLOAD_WEB_BENCH_URL) {
    config.set({
        client: Object.assign({}, config.client, {
            localloadBenchUrl: process.env.LOCALLOAD_WEB_BENCH_URL,
            mocha: {
                timeout: 60000
            }
        })
    });
}
