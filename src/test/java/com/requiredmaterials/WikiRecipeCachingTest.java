package com.requiredmaterials;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.inject.Guice;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Protocol;
import okhttp3.Response;
import okhttp3.ResponseBody;
import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class WikiRecipeCachingTest
{
	private static final String RECIPE = "{{Recipe\n|mat1 = Oak plank\n|mat1quantity = 2\n}}";

	private final Map<String, AtomicInteger> requests = new ConcurrentHashMap<>();
	private volatile Function<String, String> wiki = page -> null;
	private volatile CountDownLatch hold = new CountDownLatch(0);

	private final WikiRecipeService service = Guice.createInjector(binder ->
	{
		binder.bind(Gson.class).toInstance(new Gson());
		binder.bind(OkHttpClient.class).toInstance(new OkHttpClient.Builder().addInterceptor(chain ->
		{
			String page = chain.request().url().queryParameter("page").replace('_', ' ');
			requests.computeIfAbsent(page, p -> new AtomicInteger()).incrementAndGet();
			try
			{
				hold.await(5, TimeUnit.SECONDS);
			}
			catch (InterruptedException e)
			{
				Thread.currentThread().interrupt();
			}
			String json = wiki.apply(page);
			return new Response.Builder()
				.request(chain.request())
				.protocol(Protocol.HTTP_1_1)
				.code(json == null ? 503 : 200)
				.message("")
				.body(ResponseBody.create(MediaType.get("application/json"), json == null ? "" : json))
				.build();
		}).build());
	}).getInstance(WikiRecipeService.class);

	@Test
	public void aFailedFetchIsTriedAgain() throws Exception
	{
		assertNull(fetch("Oak hull"));

		wiki = page -> page("Oak hull", RECIPE);
		assertEquals(1, fetch("Oak hull").size());
		assertEquals(2, requests.get("Oak hull").get());
	}

	@Test
	public void aLoadedPageIsServedWhileTheWikiIsDown() throws Exception
	{
		wiki = page -> page("Oak hull", RECIPE);
		fetch("Oak hull");

		wiki = page -> null;
		assertEquals(1, fetch("Oak hull").size());
		assertEquals(1, requests.get("Oak hull").get());
	}

	@Test
	public void aMissingPageIsAskedOnce() throws Exception
	{
		wiki = page -> missing();
		fetch("Teak mast and linen sails");
		fetch("Teak mast and linen sails");
		assertEquals(1, requests.get("Teak mast and linen sails").get());
	}

	@Test
	public void aFailedCandidateEndsTheSearch() throws Exception
	{
		assertNull(fetch("Range", "Range (facility)"));
		assertEquals(Collections.singleton("Range"), requests.keySet());
	}

	@Test
	public void aDisambiguationPageIsAskedOnce() throws Exception
	{
		wiki = page -> page.equals("Keg")
			? page("Keg", "{{disambig}}\n* [[Keg (facility)]]")
			: page(page, RECIPE);
		fetch("Keg");
		fetch("Keg");
		assertEquals(1, requests.get("Keg").get());
		assertEquals(1, requests.get("Keg (facility)").get());
	}

	@Test
	public void clicksWhileAFetchIsOutShareIt() throws Exception
	{
		wiki = page -> page("Oak hull", RECIPE);
		hold = new CountDownLatch(1);
		CountDownLatch answered = new CountDownLatch(2);
		List<Integer> sizes = Collections.synchronizedList(new ArrayList<>());
		for (int i = 0; i < 2; i++)
		{
			service.fetchRecipes(List.of("Oak hull"), recipes ->
			{
				sizes.add(recipes.size());
				answered.countDown();
			});
		}
		hold.countDown();

		assertTrue(answered.await(5, TimeUnit.SECONDS));
		assertEquals(Arrays.asList(1, 1), sizes);
		assertEquals(1, requests.get("Oak hull").get());
	}

	private List<WikiRecipeService.Recipe> fetch(String... pageNames) throws InterruptedException
	{
		CountDownLatch answered = new CountDownLatch(1);
		AtomicReference<List<WikiRecipeService.Recipe>> result = new AtomicReference<>();
		service.fetchRecipes(Arrays.asList(pageNames), recipes ->
		{
			result.set(recipes);
			answered.countDown();
		});
		assertTrue(answered.await(5, TimeUnit.SECONDS));
		return result.get();
	}

	private static String page(String title, String wikitext)
	{
		JsonObject text = new JsonObject();
		text.addProperty("*", wikitext);
		JsonObject parse = new JsonObject();
		parse.addProperty("title", title);
		parse.add("wikitext", text);
		JsonObject root = new JsonObject();
		root.add("parse", parse);
		return root.toString();
	}

	private static String missing()
	{
		return "{\"error\":{\"code\":\"missingtitle\",\"info\":\"The page you specified doesn't exist.\"}}";
	}
}
