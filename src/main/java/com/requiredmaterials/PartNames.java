package com.requiredmaterials;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Sailing part naming, shared by the panel (which parts share a card) and the plugin (which wiki
 * page to fetch) - they have to agree or a part groups under a name nothing looked up.
 *
 * Skill-agnostic on purpose: "(beginner)" in a Construction name isn't a boat size, so callers
 * gate on skill first.
 */
final class PartNames
{
	private static final Pattern VARIANT_SUFFIX = Pattern.compile("\\s*\\(([^)]*)\\)$");
	private static final Pattern MAST_AND_SAILS = Pattern.compile("(?i)^(.*?) mast and (\\S+) sails$");
	private static final List<String> SAIL_FABRICS = Arrays.asList("linen", "canvas", "cotton");
	private static final String BASE = "base";
	private static final String HULL = "hull";

	private PartNames()
	{
	}

	/** "Oak hull (skiff)" -> "Oak hull". */
	static String withoutVariant(String partName)
	{
		return VARIANT_SUFFIX.matcher(partName).replaceFirst("").trim();
	}

	/** "Oak hull (skiff)" -> "Skiff", null when unsuffixed. */
	static String variantOf(String partName)
	{
		Matcher matcher = VARIANT_SUFFIX.matcher(partName);
		if (!matcher.find())
		{
			return null;
		}
		String variant = matcher.group(1).trim();
		return variant.isEmpty() ? null : capitalize(variant);
	}

	/** Raft parts carry no suffix - they're just "&lt;tier&gt; base". */
	static String boatSizeOf(String partName)
	{
		String variant = variantOf(partName);
		if (variant != null)
		{
			return variant;
		}
		return isBase(partName) ? "Raft" : null;
	}

	/**
	 * A raft's "base" and a skiff's "hull" are one slot, filed under "hull" on the wiki. A mast's
	 * fabric is dropped for the same reason the lookup tries every fabric - see {@link #pageNames}.
	 */
	static String sharedName(String partName)
	{
		String name = baseToHull(withoutVariant(partName));
		Matcher mast = MAST_AND_SAILS.matcher(name);
		return mast.matches() ? mast.group(1) + " mast and sails" : name;
	}

	/**
	 * Wiki pages to try for a part, best first.
	 *
	 * The game still names the skiff and sloop mast of four tiers with the wrong fabric - it calls
	 * teak's "Teak mast and linen sails" where both the item and the wiki say canvas - so every
	 * fabric is tried before giving up. Mahogany was fixed this way in the 3 December 2025 update;
	 * teak, camphor, ironwood and rosewood still read linen.
	 */
	static List<String> pageNames(String partName)
	{
		String name = baseToHull(withoutVariant(partName));
		Matcher mast = MAST_AND_SAILS.matcher(name);
		if (!mast.matches())
		{
			return Collections.singletonList(name);
		}

		List<String> names = new ArrayList<>();
		names.add(name);
		for (String fabric : SAIL_FABRICS)
		{
			String alternative = mast.group(1) + " mast and " + fabric + " sails";
			if (!alternative.equalsIgnoreCase(name))
			{
				names.add(alternative);
			}
		}
		return names;
	}

	static String capitalize(String s)
	{
		return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
	}

	private static String baseToHull(String partName)
	{
		return isBase(partName)
			? partName.substring(0, partName.length() - BASE.length()) + HULL
			: partName;
	}

	private static boolean isBase(String partName)
	{
		return partName.toLowerCase(Locale.ROOT).endsWith(BASE);
	}
}
