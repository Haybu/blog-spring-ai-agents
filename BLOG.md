# Building multi-agent AI systems with Java and Spring AI

If you've explored multi-agent tutorials in Python, you've probably met this software team before. An architect drafts a design, a developer writes the code, and a reviewer checks it. How would you put that same crew to work inside a Spring Boot application?

**Spring AI** gives Java developers a starting point for building an individual agent. Its `ChatClient` API lets you give a model instructions, make tools available to it, and map its response to a Java object. Spring AI 2.1 also added support for condensing long conversations to manage session memory and requesting confirmation before a tool runs.

Now consider the handoff between two agents. The developer needs the architect's design. The reviewer needs the developer's code. Who decides when each agent runs, what it receives, and which results to keep?

That's where **Spring AI Agent** comes in. This new incubating project builds on Spring AI 2.1 with a typed `Agent<I, O>` interface and a graph API for coordinating agents. The type parameters describe what goes in and what comes out. You can connect several agents in a graph, then expose the whole workflow through that same interface.

In this walkthrough, we'll use **Java 27, Spring Boot 4.2.1, and Spring AI 2.1.1** to register agents as Spring beans, pass results through an immutable Java record, and define the execution order in Java. These familiar Spring patterns let us test each handoff independently as the workflow grows.

## Design the graph around the handoffs

Our sample input is `async task queue with retry logic`. The crew designs the queue, generates a Python module, and reviews it. **Java runs the entire workflow.** Python appears only in the generated code, so you can run the demo without a Python installation.

The work has a natural order, so we'll use a **deterministic graph**. Each node represents a task. The connections fix which task runs next, while the content each agent generates can vary.

```mermaid
flowchart LR
    T[Topic] --> A[Architect]
    A -->|Design| D[Developer]
    D -->|Python code| R[Reviewer]
    R -->|Review| S[Final State]
    A -. Design .-> S
    D -. Python code .-> S
```

Solid arrows show the sequence. Dotted arrows show which earlier results the application keeps for the final output.

## 1. Set up the Spring Boot project

Create a Maven project with Spring Boot 4.2.1 and JDK 27. In `pom.xml`, add `<spring-ai.version>2.1.1</spring-ai.version>` to the existing `<properties>` block. Then add these two sections under `<project>`, merging them with any existing entries.

```xml
<dependencyManagement>
  <dependencies>
    <dependency>
      <groupId>org.springframework.ai</groupId>
      <artifactId>spring-ai-bom</artifactId>
      <version>${spring-ai.version}</version>
      <type>pom</type>
      <scope>import</scope>
    </dependency>
  </dependencies>
</dependencyManagement>

<dependencies>
  <dependency>
    <groupId>org.springframework.ai</groupId>
    <artifactId>spring-ai-starter-model-openai</artifactId>
  </dependency>
  <dependency>
    <groupId>org.springframework.experimental.ai</groupId>
    <artifactId>spring-ai-agent</artifactId>
    <version>0.8.1</version>
  </dependency>
</dependencies>
```

The Spring AI bill of materials (BOM) manages the OpenAI starter's version. The starter supplies the model integration and a `ChatClient.Builder`. The incubating `spring-ai-agent` module has its own release cycle, so we specify its version explicitly. It provides the two building blocks we'll use throughout this post. **`ChatClientAgent`** wraps a model interaction as a typed agent. **`GraphAgent`** wraps a workflow as another typed agent.

Configure the OpenAI Responses API in `application.yaml`. Use a model available to your account. The sample uses this configuration.

```yaml
spring:
  ai:
    openai:
      chat:
        ai: responses
      responses:
        model: gpt-6.2-astre
```

## 2. Define what each agent returns

All three agents implement `Agent<String, State>`. The first type describes the text an agent receives. The second describes the Java object the application expects back. Define that object as a record.

```java
public record State(
    @Nullable @JsonPropertyDescription("The proposed architecture")
    String architecture,
    @Nullable @JsonPropertyDescription("The Python implementation")
    String implementation,
    @Nullable @JsonPropertyDescription("The code review")
    String review
) {}
```

Jackson's `@JsonPropertyDescription` describes each field in the JSON schema. The fields are nullable because each agent supplies only one part of the result. After the architect runs, for example, the application has a design and two empty fields.

## 3. Give each agent a role

Inside the `@SpringBootApplication` class, define a factory that combines a role and a goal into a system prompt. Spring injects a `ChatClient.Builder` into each bean method, so each agent can use the same model with its own instructions.

```java
private Agent<String, State> getAgent(ChatClient.Builder builder,
                                      String role, String goal) {
    ChatClient client = builder
        .defaultSystem(role + "\n" + goal)
        .defaultAdvisors(StructuredOutputValidationAdvisor.builder()
            .outputType(State.class)
            .maxRepeatAttempts(3)
            .build())
        .build();
    return ChatClientAgent.of(client, State.class);
}
```

The two references to `State.class` serve different purposes. The advisor validates the response against the expected schema and allows up to three repeat attempts. `ChatClientAgent.of` wraps the client as an agent that returns a typed `State`. Schema validation can catch malformed output, but valid JSON can still contain faulty Python.

Now register the three beans. These prompts are shortened for clarity.

```java
@Bean
Agent<String, State> architect(ChatClient.Builder builder) {
    return getAgent(builder, "You are a systems architect.",
        "Design the system in under 200 words. Return only the architecture field as JSON.");
}

@Bean
Agent<String, State> developer(ChatClient.Builder builder) {
    return getAgent(builder, "You are a Python 3.14 developer.",
        "Implement the design in one module under 80 lines. Return only the implementation field as JSON.");
}

@Bean
Agent<String, State> reviewer(ChatClient.Builder builder) {
    return getAgent(builder, "You are a code reviewer.",
        "Check for bugs, edge cases and type safety. Return only the review field as JSON.");
}
```

## 4. Pass results between nodes

Register an `ApplicationRunner` bean with parameters named `architect`, `developer`, and `reviewer`. All three have the same Java type, so matching the parameter names to the bean names lets Spring distinguish them. Put the following graph setup inside the runner's lambda.

```java
var isolated = ExecutionContextPropagation.ISOLATED;
Node<String, State> architectNode =
    AgentNodes.subAgent("architect", architect, isolated);

Node<State, State> developerNode = AgentNodes.builder("developer")
    .inputType(State.class)
    .outputType(State.class)
    .action((previous, ctx) -> {
        State dev = developer.nestedResult(
            previous.architecture(), ctx, "developer", isolated).output();
        return new State(previous.architecture(), dev.implementation(), null);
    })
    .build();

Node<State, State> reviewerNode = AgentNodes.builder("reviewer")
    .inputType(State.class)
    .outputType(State.class)
    .action((previous, ctx) -> {
        State rev = reviewer.nestedResult(
            previous.implementation(), ctx, "reviewer", isolated).output();
        return new State(previous.architecture(),
                         previous.implementation(), rev.review());
    })
    .build();
```

The architect maps the original topic directly to a `State`, so `subAgent` handles that step. The next two nodes have an extra job. Each receives the accumulated record, selects one string for its agent, and builds a new record that preserves earlier work.

That distinction explains why the developer **node** accepts a `State` while the developer **agent** accepts a `String`. With isolated execution contexts, the handoff is explicit. You can see exactly what reaches the model by reading the first argument to `nestedResult`.

## 5. Execute the graph on startup

Chain the nodes with `then`. Wrapping the graph in a `GraphAgent` gives the entire crew the same `Agent<String, State>` interface as an individual agent. The caller submits one topic and gets one complete record.

```java
Graph<String, State> graph = Graph.sequence(architectNode)
    .then(developerNode)
    .then(reviewerNode)
    .build();

Agent<String, State> crew = GraphAgent.builder(graph).build();
State result = crew.result("topic: async task queue with retry logic").output();

IO.println("Architecture:\n" + result.architecture());
IO.println("Implementation:\n" + result.implementation());
IO.println("Review:\n" + result.review());
```

## 6. Run the crew

From the project root, set your API key and start the app.

```sh
export SPRING_AI_OPENAI_API_KEY="your-api-key"
./mvnw spring-boot:run
```

Spring Boot runs the graph on startup and prints **Architecture**, **Implementation**, and **Review**. The generated Python is printed for inspection. The application never executes it.

## What makes Spring AI Agent composable?

Look at the two boundaries we created. At the model boundary, `ChatClientAgent` turns a prompt and a response schema into an `Agent<String, State>`. At the workflow boundary, `GraphAgent` exposes three coordinated steps through that same interface.

That symmetry gives us a useful option. Suppose a larger workflow needs the entire crew as its first step. We can reuse the same `subAgent` method we used for the architect.

```java
Node<String, State> crewNode = AgentNodes.subAgent(
    "crew", crew, ExecutionContextPropagation.ISOLATED);
```

The outer graph can now pass the completed `State` to another node without knowing how many agents produced it. We can add a validation step inside the crew or change which fields reach each model while keeping the caller's code intact.

That's the design idea worth taking from Spring AI Agent. **A team of agents can itself be an agent.** Define the input and output first, then use Java to make every handoff in between explicit.

For the complete implementation and more details, explore the [Spring AI multi-agent example on GitHub](https://github.com/Haybu/blog-spring-ai-agents).
