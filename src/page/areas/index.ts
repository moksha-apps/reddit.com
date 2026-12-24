import type { Area } from "../area.ts";
import { communities } from "./communities.ts";
import { inbox } from "./inbox.ts";
import { profiles } from "./profiles.ts";
import { reading } from "./reading.ts";
import { search } from "./search.ts";
import { settings } from "./settings.ts";
import { writing } from "./writing.ts";

export const areas: Area[] = [reading, search, communities, profiles, inbox, settings, writing];
