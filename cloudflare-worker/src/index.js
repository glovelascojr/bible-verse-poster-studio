import { createWorkerHandler } from "./handlers.js";

const handler = createWorkerHandler();

export default {
  async fetch(request, env, _ctx) {
    return handler(request, env);
  },
};
