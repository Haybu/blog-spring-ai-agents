# A Java AI agents crew with Spring AI

This Spring Boot console app uses the incubating Spring AI Agent project to create a multi AI agents that run sequentially to accomplish a task. In this demo the AI agents crew turns a technical topic into a design, Python code, and a code review.

## How the crew works

[BlogApplication.java](src/main/java/io/agilehandy/blog/BlogApplication.java) creates three `ChatClientAgent` beans, each with its own role and instructions.

1. **Architect** turns the topic into a short design.
2. **Developer** uses the design to write a Python 3.14 module.
3. **Reviewer** checks the code for bugs, edge cases, and type safety.

`Graph.sequence(architectNode).then(developerNode).then(reviewerNode)` fixes the execution order. That makes the graph deterministic, even though the model's answers can vary. Each step adds its result to a Java [State](src/main/java/io/agilehandy/blog/State.java) record. The app prints all three results on startup.

## Setup and run

Use JDK 27 and the included Maven wrapper. The [Maven build](pom.xml) targets Java 25 and uses Spring Boot 4.2.1, Spring AI 2.1.1 with the OpenAI starter, and Spring AI Agent 0.8.1.

[application.yaml](src/main/resources/application.yaml) selects the OpenAI Responses API and the `gpt-6.2-astre` model. Set your OpenAI API key and run from the project root.

```sh
export SPRING_AI_OPENAI_API_KEY="your-api-key"
./mvnw spring-boot:run
```

To try another topic, edit the string passed to `sequentialAgent.result(...)` in `BlogApplication.java` and rerun the command.
