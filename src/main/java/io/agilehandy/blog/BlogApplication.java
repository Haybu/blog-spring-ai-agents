package io.agilehandy.blog;

import org.springframework.ai.agent.Agent;
import org.springframework.ai.agent.ExecutionContextPropagation;
import org.springframework.ai.agent.chatclient.ChatClientAgent;
import org.springframework.ai.agent.graph.GraphAgent;
import org.springframework.ai.agent.graph.builtins.AgentNodes;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.StructuredOutputValidationAdvisor;
import org.springframework.ai.graph.Graph;
import org.springframework.ai.graph.Node;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

@SpringBootApplication
public class BlogApplication {

	public static void main(String[] args) {
		SpringApplication.run(BlogApplication.class, args);
	}

	@Bean
	public Agent<String, State> architect(ChatClient.Builder builder) {
		return getAgent(builder,
				"You are an experienced Systems Architect.",
				"Design a brief, clean architecture (under 200 words) for the provided topic. Populate only the 'architecture' field in the JSON response and omit the other fields.");
	}

	@Bean
	public Agent<String, State> developer(ChatClient.Builder builder) {
		return getAgent(builder,
				"You are a senior developer specializing in Python 3.14.",
				"Implement clean, production-ready Python code in a single concise module (under 80 lines) for the provided architecture. Populate only the 'implementation' field in the JSON response and omit the other fields.");
	}

	@Bean
	public Agent<String, State> reviewer(ChatClient.Builder builder) {
		return getAgent(builder,
				"You are a meticulous code reviewer ensuring reliability and clean standards.",
				"Provide a concise bulleted audit (under 200 words) of the provided code for bugs, edge cases, and type safety. Populate only the 'review' field in the JSON response and omit the other fields.");
	}

	private Agent<String, State> getAgent(ChatClient.Builder builder, String backStory, String goal) {
		ChatClient chatClient = builder
				.defaultSystem(backStory + "\n" + goal)
				.defaultAdvisors(StructuredOutputValidationAdvisor.builder()
						.outputType(State.class)
						.maxRepeatAttempts(3)
						.build())
				.build();
		return ChatClientAgent.of(chatClient, State.class);
	}

	@Bean
	public ApplicationRunner runner(Agent<String, State> architect, Agent<String, State> developer,
									Agent<String, State> reviewer) {
		return args -> {
			// construct the graph
			Node<String, State> architectNode = AgentNodes.subAgent("architect", architect,
					ExecutionContextPropagation.ISOLATED);

			Node<State, State> developerNode = AgentNodes.builder("developer")
					.inputType(State.class)
					.outputType(State.class)
					.action((previous, ctx) -> {
						State dev = developer.nestedResult(previous.architecture(), ctx, "developer",
								ExecutionContextPropagation.ISOLATED).output();
						return new State(previous.architecture(), dev.implementation(), null);
					})
					.build();

			Node<State, State> reviewerNode = AgentNodes.builder("reviewer")
					.inputType(State.class)
					.outputType(State.class)
					.action((previous, ctx) -> {
						State rev = reviewer.nestedResult(previous.implementation(), ctx, "reviewer",
								ExecutionContextPropagation.ISOLATED).output();
						return new State(previous.architecture(), previous.implementation(), rev.review());
					})
					.build();

			Graph<String, State> graph = Graph.sequence(architectNode)
					.then(developerNode)
					.then(reviewerNode)
					.build();

			// build the graph
			Agent<String, State> sequentialAgent = GraphAgent.builder(graph).build();

			// execute the graph
			State result = sequentialAgent.result("topic: async task queue with retry logic").output();

			// result
			IO.println("Architecture:\n" + result.architecture());
			IO.println("\n\nImplementation:\n" + result.implementation());
			IO.println("\n\nReview:\n" + result.review());
		};
	}

}
