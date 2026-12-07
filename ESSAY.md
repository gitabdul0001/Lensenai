I'm Abdul Mazid, a second-year Electrical and Electronic Engineering student at Khulna University of Engineering and Technology (KUET) in Bangladesh. I'm a programmer who loves building with AI — I've built my own LLM-powered personal assistant, hunt for bugs in public bounty programs, and spend most of my free time turning ideas into working software. My experience spans Kotlin, Python, and web technologies, and I'm drawn to projects where AI meets everyday life.

My project is Lensenai, a cross-platform app that turns the world around you into a classroom. Point your camera at anything — a plant, a machine, a dish, a street sign — and the app identifies it, pulls live facts about it from the web, and lays the knowledge over the photo itself as tappable hotspots. Tap any part of the picture and a detail card opens with facts about exactly that spot, plus a fun fact. A quiz mode then tests what you just learned, with scores and streaks to keep it playful.

I built it because learning should be instant and interactive. Textbooks are static; the world is not. A student walking past a transformer, a flower, or a historical plaque should be able to learn about it in seconds, not after an hour of searching.

I built Lensenai with Kotlin Multiplatform and Compose Multiplatform, sharing nearly all code between Android and desktop. The AI vision comes from SubQ Savant, which reads the photo, and live facts come from the context.dev web API. Networking runs on Ktor, and all API keys stay on the user's own device — the app asks each user for their own keys in Settings, so nothing secret ever lands in the repository.

Building Lensenai taught me that one shared codebase can serve two platforms well, and I hope it helps curious students learn faster.
