/** The same rooms behind a key, for measuring cost on Cloudflare (docs/server-host.md). Deploy, measure, delete. */
import worker from "./index";
export { ServerHostedRoom } from "./index";

export default {
  async fetch(request: Request, env: Parameters<typeof worker.fetch>[1] & { KEY?: string }): Promise<Response> {
    if (!env.KEY || new URL(request.url).searchParams.get("key") !== env.KEY) return new Response("not found\n", { status: 404 });
    return worker.fetch(request, env);
  },
};
